"""외부 전사 보정(Gemini): 요청 모양, 응답 검사·fallback, 동의·기능 플래그, 모델 버전 표시, 로그에 글 없음."""

import base64
import json
import os
import sys
import tempfile
import threading
import time
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # vision/

from fastapi.testclient import TestClient  # noqa: E402

from app.main import Settings, create_app, default_stt_fix  # noqa: E402
from app.service import ticket  # noqa: E402
from app.service.audio import MODEL_VERSION  # noqa: E402
from app.service.recorded import transcribe_file  # noqa: E402
from app.stt.chunker import Segment  # noqa: E402
from app.stt.gemini_fix import (FixOutcome, FixRejected, GMS_GEMINI, GeminiFix, build_body, merge,  # noqa: E402
                                plausible, wav_bytes)
from tests.test_audio_stream import audio_header, pcm  # noqa: E402
from tests.test_recorded_mp4 import write_mp4  # noqa: E402
from tests.test_stream_session import ROUND, SECRET, STREAM, header  # noqa: E402
from tests.test_vision_api import FakeAnalyzer, fake_transcribe  # noqa: E402

KEY = "test-gms-key-not-real"
SEGMENTS = [Segment(0, 2_000, "안녕하세요 저는 지원자 김입니다"), Segment(2_500, 5_000, "음 프로젝트에서 백엔드를 맡았습니다")]
SECRET_WORDS = ("안녕하세요", "프로젝트", "고친글", KEY)


def reply(items) -> dict:
    return {"candidates": [{"content": {"parts": [{"text": json.dumps(items, ensure_ascii=False)}]}}]}


def good_items():
    return [{"id": 0, "text": "안녕하세요 저는 지원자 김진입니다"}, {"id": 1, "text": "음 프로젝트에서 백엔드를 맡았습니다"}]


class RequestTest(unittest.TestCase):
    def test_body_has_numbered_segments_wav_and_deterministic_json_reply(self):
        audio = np.zeros(16_000, dtype=np.float32)
        body = build_body(wav_bytes(audio), SEGMENTS)
        text, data = body["contents"][0]["parts"]
        self.assertIn("0 [0.0-2.0] 안녕하세요 저는 지원자 김입니다", text["text"])
        self.assertIn("1 [2.5-5.0] 음 프로젝트에서", text["text"])
        self.assertIn("군말", text["text"])  # 군말 지표(SpeechMetrics.FILLERS)를 위해 남기라고 한다
        wav = base64.b64decode(data["inline_data"]["data"])
        self.assertEqual((data["inline_data"]["mime_type"], wav[:4], wav[8:12]), ("audio/wav", b"RIFF", b"WAVE"))
        self.assertEqual(len(wav), 44 + 2 * 16_000)
        self.assertEqual(body["generationConfig"], {"temperature": 0, "responseMimeType": "application/json"})

    def test_posts_to_gms_gemini_with_key_header(self):
        seen = {}

        def post(url, body, headers, timeout):
            seen.update(url=url, headers=headers, timeout=timeout, body=json.loads(body))
            return reply(good_items())

        out = GeminiFix(KEY, timeout_s=7, post=post).apply(np.zeros(8000, np.float32), SEGMENTS, MODEL_VERSION)
        self.assertEqual(seen["url"], GMS_GEMINI + "gemini-2.5-flash:generateContent")
        self.assertEqual(seen["headers"]["x-goog-api-key"], KEY)
        self.assertEqual(seen["timeout"], 7)
        self.assertEqual(out.outcome, "applied")

    def test_needs_a_key(self):
        with self.assertRaises(ValueError):
            GeminiFix("")


class MergeTest(unittest.TestCase):
    def test_replaces_text_and_keeps_times(self):
        fixed, accepted, rejected = merge(SEGMENTS, json.dumps(good_items(), ensure_ascii=False))
        self.assertEqual([(s.start_ms, s.end_ms) for s in fixed], [(0, 2_000), (2_500, 5_000)])
        self.assertEqual(fixed[0].text, "안녕하세요 저는 지원자 김진입니다")
        self.assertEqual((accepted, rejected), (2, 0))

    def test_code_fence_is_tolerated(self):
        fixed, _, _ = merge(SEGMENTS, "```json\n" + json.dumps(good_items(), ensure_ascii=False) + "\n```")
        self.assertEqual(len(fixed), 2)

    def test_structural_mismatches_reject_the_whole_reply(self):
        cases = {
            "bad_json": "음성을 받아 적으면",
            "not_array": json.dumps({"id": 0, "text": "x"}),
            "count_mismatch": json.dumps(good_items()[:1]),
            "id_mismatch": json.dumps([good_items()[1] | {"id": 1}, good_items()[0] | {"id": 0}]),
        }
        for code, text in cases.items():
            with self.subTest(code), self.assertRaisesRegex(FixRejected, code):
                merge(SEGMENTS, text)
        with self.assertRaisesRegex(FixRejected, "id_mismatch"):
            merge(SEGMENTS, json.dumps([{"id": "0", "text": "a"}, {"id": 1, "text": "b"}]))

    def test_implausible_or_empty_segment_keeps_whisper_text(self):
        segments = SEGMENTS + [Segment(6_000, 7_000, "네 그렇습니다")]
        items = good_items() + [{"id": 2, "text": "네 그렇습니다 " + "그리고 제가 말하지 않은 아주 긴 문장이 붙었습니다" * 3}]
        fixed, accepted, rejected = merge(segments, json.dumps(items, ensure_ascii=False))
        self.assertEqual(fixed[2].text, "네 그렇습니다")
        self.assertEqual((accepted, rejected), (2, 1))
        items[2]["text"] = "  "
        self.assertEqual(merge(segments, json.dumps(items, ensure_ascii=False))[0][2].text, "네 그렇습니다")

    def test_too_many_rejected_segments_reject_the_reply(self):
        items = [{"id": 0, "text": ""}, {"id": 1, "text": ""}]
        with self.assertRaisesRegex(FixRejected, "too_many_rejected"):
            merge(SEGMENTS, json.dumps(items))

    def test_length_bounds(self):
        self.assertTrue(plausible("네", "네 맞습니다"))  # 짧은 구간은 여유를 둔다
        self.assertTrue(plausible("저는 백엔드 개발자입니다", "저는 백앤드 개발자 입니다"))
        self.assertFalse(plausible("저는 백엔드 개발자입니다 그래서 지원했습니다", "네"))
        self.assertFalse(plausible("네", "네" * 20))


class FallbackTest(unittest.TestCase):
    audio = np.zeros(16_000, dtype=np.float32)

    def outcome(self, post, timeout_s=5.0) -> FixOutcome:
        return GeminiFix(KEY, timeout_s=timeout_s, post=post).apply(self.audio, SEGMENTS, MODEL_VERSION)

    def assert_fallback(self, out: FixOutcome, outcome: str):
        self.assertEqual(out.outcome, outcome)
        self.assertEqual(out.segments, SEGMENTS)
        self.assertEqual(out.model_version, MODEL_VERSION)

    def test_success_tags_the_model_version(self):
        out = self.outcome(lambda *a: reply(good_items()))
        self.assertEqual(out.model_version, "faster-whisper-small-int8@536b066+gemini-2.5-flash-fix")
        self.assertLessEqual(len(out.model_version), 100)  # internal.yaml·transcript_revisions.model_version

    def test_http_error_falls_back(self):
        def post(*a):
            raise urllib.error.HTTPError("u", 429, "busy", {}, None)
        self.assert_fallback(self.outcome(post), "fallback_http_429")

    def test_network_error_falls_back(self):
        def post(*a):
            raise OSError("connection refused")
        self.assert_fallback(self.outcome(post), "fallback_OSError")

    def test_bad_replies_fall_back(self):
        self.assert_fallback(self.outcome(lambda *a: {"candidates": []}), "fallback_no_candidate")
        self.assert_fallback(self.outcome(lambda *a: reply(good_items()[:1])), "fallback_count_mismatch")
        blocked = {"candidates": [{"content": {"parts": [{"text": ""}]}}]}
        self.assert_fallback(self.outcome(lambda *a: blocked), "fallback_empty_reply")

    def test_hard_timeout_does_not_wait_for_a_slow_reply(self):
        release = threading.Event()

        def slow(*a):
            release.wait(5)
            return reply(good_items())

        started = time.perf_counter()
        out = self.outcome(slow, timeout_s=0.2)
        self.assertLess(time.perf_counter() - started, 2)
        release.set()
        self.assert_fallback(out, "fallback_timeout")

    def test_nothing_to_fix_does_not_call(self):
        def post(*a):
            raise AssertionError("호출하면 안 된다")
        out = GeminiFix(KEY, post=post).apply(self.audio, [], MODEL_VERSION)
        self.assertEqual((out.segments, out.model_version, out.outcome), ([], MODEL_VERSION, "skipped_empty"))

    def test_logs_counts_only_never_text_audio_or_key(self):
        for post in (lambda *a: reply(good_items()), lambda *a: reply([{"id": 9, "text": "고친글"}] * 2)):
            with self.assertLogs("uvicorn.error.stt_fix", "INFO") as logs:
                self.outcome(post)
            line = "\n".join(logs.output)
            self.assertIn("segments=2", line)
            for word in SECRET_WORDS:
                self.assertNotIn(word, line)


class FakeFix:
    """GeminiFix 와 같은 apply 모양. 받은 음성 길이와 구간 수를 기록한다."""
    tag = "gemini-test-fix"

    def __init__(self):
        self.calls = []

    def apply(self, audio, segments, model_version, stream="-"):
        self.calls.append((len(audio), len(segments)))
        fixed = [Segment(s.start_ms, s.end_ms, "고친 " + s.text) for s in segments]
        return FixOutcome(fixed, f"{model_version}+{self.tag}", "applied", len(fixed), 0)


class GatingTest(unittest.TestCase):
    def setUp(self):
        self.models = tempfile.TemporaryDirectory()
        self.settings = Settings(SECRET, None, None, Path(self.models.name), auth_timeout_s=1.0)

    def tearDown(self):
        self.models.cleanup()

    def live(self, fix, **claims):
        transcripts = []
        app = create_app(self.settings, FakeAnalyzer, lambda r, b: None, lambda: fake_transcribe,
                         lambda r, t: transcripts.append(t), stt_fix=fix)
        body = {"round_id": ROUND, "stream_id": STREAM, "input_revision": 1, "exp": 4_000_000_000} | claims
        with TestClient(app).websocket_connect("/ws/video") as ws:
            ws.send_json({"type": "auth", "ticket": ticket.sign(body, SECRET)})
            self.assertEqual(ws.receive_json(), {"type": "ready"})
            ws.send_text(header(0, 0))
            ws.send_bytes(b"jpeg")
            for i in range(3):
                data = pcm(1)
                ws.send_json(audio_header(i, i * 1000, data))
                ws.send_bytes(data)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json()["type"], "done")
        (t,) = transcripts
        return t

    def test_consented_ticket_fixes_the_whole_answer_once(self):
        fix = FakeFix()
        t = self.live(fix, external_stt=True)
        self.assertEqual(fix.calls, [(3 * 16_000, 1)])  # 답변 전체 음성, 끝난 뒤 한 번
        self.assertEqual(t["model_version"], MODEL_VERSION + "+gemini-test-fix")
        self.assertTrue(t["spans"][0]["text"].startswith("고친 "))

    def test_without_consent_audio_is_not_sent(self):
        for claims in ({}, {"external_stt": False}):
            fix = FakeFix()
            t = self.live(fix, **claims)
            self.assertEqual(fix.calls, [])
            self.assertEqual(t["model_version"], MODEL_VERSION)

    def test_flag_off_or_missing_key_means_no_fixer(self):
        base = dict(ticket_secret=SECRET, api_base_url=None, internal_token=None, model_dir=Path("."))
        self.assertIsNone(default_stt_fix(Settings(**base)))
        self.assertIsNone(default_stt_fix(Settings(**base, stt_gemini_fix=True)))
        self.assertIsNone(default_stt_fix(Settings(**base, gms_key=KEY)))
        made = default_stt_fix(Settings(**base, stt_gemini_fix=True, gms_key=KEY, stt_gemini_timeout_s=9))
        self.assertIsInstance(made, GeminiFix)
        self.assertEqual((made.model, made.timeout_s), ("gemini-2.5-flash", 9))
        # 플래그가 꺼진 앱은 동의한 입장권이어도 보내지 않는다(기본 Settings)
        self.assertEqual(self.live(None, external_stt=True)["model_version"], MODEL_VERSION)

    def test_env_default_is_off(self):
        with mock.patch.dict(os.environ, {"GMS_KEY": KEY}, clear=False):
            os.environ.pop("STT_GEMINI_FIX", None)
            self.assertFalse(Settings.from_env().stt_gemini_fix)
        with mock.patch.dict(os.environ, {"STT_GEMINI_FIX": "true", "GMS_KEY": KEY}):
            s = Settings.from_env()
            self.assertEqual((s.stt_gemini_fix, s.gms_key), (True, KEY))

    def test_ticket_external_stt_must_be_boolean(self):
        body = {"round_id": ROUND, "stream_id": STREAM, "input_revision": 1, "exp": 4_000_000_000}
        self.assertTrue(ticket.verify(ticket.sign(body | {"external_stt": True}, SECRET), SECRET)["external_stt"])
        with self.assertRaises(ticket.TicketError):
            ticket.verify(ticket.sign(body | {"external_stt": "yes"}, SECRET), SECRET)

    def test_mp4_path_uses_the_same_fix(self):
        claims = {"round_id": "r", "stream_id": "s", "input_revision": 1}
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "answer.mp4"
            write_mp4(file)
            fix = FakeFix()
            out = transcribe_file(file, claims, lambda samples: [(0.0, 0.3, "답변")], fix=fix)
            plain = transcribe_file(file, claims, lambda samples: [(0.0, 0.3, "답변")])
        self.assertEqual(len(fix.calls), 1)
        self.assertEqual(out["spans"][0]["text"], "고친 답변")
        self.assertEqual(out["model_version"], MODEL_VERSION + "+gemini-test-fix")
        self.assertEqual((plain["spans"][0]["text"], plain["model_version"]), ("답변", MODEL_VERSION))


if __name__ == "__main__":
    unittest.main()
