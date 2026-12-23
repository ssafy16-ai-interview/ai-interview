import json
import sys
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # vision/

from fastapi.testclient import TestClient  # noqa: E402
from starlette.websockets import WebSocketDisconnect  # noqa: E402

from app.main import Settings, create_app  # noqa: E402
from app.service import ticket  # noqa: E402
from app.service.api_client import ObservationSendError, post_batches, post_transcript  # noqa: E402
from app.service.recorded import InvalidRecording  # noqa: E402
from app.service.session import FrameError  # noqa: E402
from tests.test_nonverbal_observe import row  # noqa: E402
from tests.test_audio_stream import audio_header, pcm  # noqa: E402
from tests.test_stream_session import ROUND, SECRET, STREAM, header  # noqa: E402


def good_ticket():
    return ticket.sign({"round_id": ROUND, "stream_id": STREAM, "input_revision": 1, "exp": 4_000_000_000}, SECRET)


class FakeAnalyzer:
    def __init__(self):
        self.closed = False

    def __call__(self, data, rot, ms):
        return row(ms / 1000)

    def close(self):
        self.closed = True


def fake_transcribe(chunk):
    return [(0.0, len(chunk) / 16000, "말")]


class VisionApiTest(unittest.TestCase):
    def setUp(self):
        self.sent = []
        self.transcripts = []
        self.analyzers = []
        self.models = tempfile.TemporaryDirectory()
        self.settings = Settings(SECRET, None, None, Path(self.models.name), auth_timeout_s=1.0)

    def tearDown(self):
        self.models.cleanup()

    def client(self, sender=None, stt=None, transcript_sender=None):
        def make():
            a = FakeAnalyzer()
            self.analyzers.append(a)
            return a
        return TestClient(create_app(self.settings, make, sender or (lambda r, b: self.sent.append((r, b))),
                                     stt or (lambda: fake_transcribe),
                                     transcript_sender or (lambda r, t: self.transcripts.append((r, t)))))

    def send_audio(self, ws, seconds, start_seq=0):
        for i in range(seconds):
            data = pcm(1)
            ws.send_json(audio_header(start_seq + i, i * 1000, data))
            ws.send_bytes(data)

    def stream(self, ws, frames):
        ws.send_json({"type": "auth", "ticket": good_ticket()})
        self.assertEqual(ws.receive_json(), {"type": "ready"})
        for i in range(frames):
            ws.send_text(header(i, i * 100))
            ws.send_bytes(b"jpeg")

    def test_health_needs_secret_and_models(self):
        c = self.client()
        self.assertEqual(c.get("/health").status_code, 503)
        for name in ("face_landmarker.task", "hand_landmarker.task"):
            (Path(self.models.name) / name).write_bytes(b"x")
        self.assertEqual(c.get("/health").json()["status"], "ok")

    def test_broken_analyzer_shows_in_health_and_stream(self):
        for name in ("face_landmarker.task", "hand_landmarker.task"):
            (Path(self.models.name) / name).write_bytes(b"x")

        def broken():
            raise OSError("libEGL.so.1: cannot open shared object file")
        c = TestClient(create_app(self.settings, broken, lambda r, b: None, lambda: fake_transcribe))
        h = c.get("/health")
        self.assertEqual((h.status_code, h.json()["analyzer"]), (503, False))
        with c.websocket_connect("/ws/video") as ws:
            ws.send_json({"type": "auth", "ticket": good_ticket()})
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "ANALYZER_UNAVAILABLE"})
            with self.assertRaises(WebSocketDisconnect) as cm:
                ws.receive_json()
            self.assertEqual(cm.exception.code, 1011)

    def test_full_stream_sends_batches_and_reports_done(self):
        with self.client().websocket_connect("/ws/video") as ws:
            self.stream(ws, 40)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "done", "batches": 1})
        (round_id, batches), = self.sent
        self.assertEqual(round_id, ROUND)
        self.assertEqual(batches[0]["stream_id"], STREAM)
        self.assertTrue(self.analyzers[0].closed)

    def test_bad_frame_is_reported_and_stream_continues(self):
        with self.client().websocket_connect("/ws/video") as ws:
            self.stream(ws, 5)
            ws.send_bytes(b"no header")
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "NO_HEADER"})
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json()["type"], "done")

    def test_wrong_or_missing_ticket_is_rejected_without_analysis(self):
        for first in ({"type": "auth", "ticket": "forged.sig"}, {"type": "frame"}):
            with self.subTest(first=first):
                with self.client().websocket_connect("/ws/video") as ws:
                    ws.send_json(first)
                    with self.assertRaises(WebSocketDisconnect) as cm:
                        ws.receive_json()
                    self.assertEqual(cm.exception.code, 1008)
        self.assertEqual(self.analyzers, [])
        self.assertEqual(self.sent, [])

    def test_disconnect_mid_stream_still_sends_what_was_seen(self):
        # TestClient 는 with 블록을 나가면 서버 작업을 취소한다(uvicorn 은 끊겨도 이어 간다).
        # 그래서 끊은 뒤 블록 안에서 전송을 기다린다.
        with self.client().websocket_connect("/ws/video") as ws:
            self.stream(ws, 10)
            ws.close(1001)
            for _ in range(200):
                if self.sent:
                    break
                time.sleep(0.01)
        self.assertEqual(len(self.sent), 1)

    def test_frames_and_audio_interleaved_send_transcript(self):
        with self.client().websocket_connect("/ws/video") as ws:
            ws.send_json({"type": "auth", "ticket": good_ticket()})
            self.assertEqual(ws.receive_json(), {"type": "ready"})
            for i in range(25):  # 1초마다 프레임 10장 + 음성 1초
                for k in range(10):
                    ws.send_text(header(i * 10 + k, i * 1000 + k * 100))
                    ws.send_bytes(b"jpeg")
                data = pcm(1)
                ws.send_json(audio_header(i, i * 1000, data))
                ws.send_bytes(data)
            ws.send_json({"type": "end"})
            done = ws.receive_json()
        self.assertEqual(done["type"], "done")
        self.assertEqual(done["transcript_spans"], 2)  # 20초 조각 + 남은 조각
        (round_id, t), = self.transcripts
        self.assertEqual((round_id, t["stream_id"], t["input_revision"]), (ROUND, STREAM, 1))
        self.assertEqual([s["sequence"] for s in t["spans"]], [0, 1])
        self.assertEqual(len(self.sent), 1)

    def test_no_audio_sends_no_transcript(self):
        with self.client().websocket_connect("/ws/video") as ws:
            self.stream(ws, 3)
            ws.send_json({"type": "end"})
            self.assertNotIn("transcript_spans", ws.receive_json())
        self.assertEqual(self.transcripts, [])

    def test_stt_unavailable_keeps_video(self):
        def broken():
            raise OSError("model missing")
        with self.client(stt=broken).websocket_connect("/ws/video") as ws:
            self.stream(ws, 3)
            self.send_audio(ws, 2)
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "STT_UNAVAILABLE"})
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "done", "batches": 1})
        self.assertEqual(len(self.sent), 1)
        self.assertEqual(self.transcripts, [])

    def test_stt_failure_mid_stream_drops_partial_transcript(self):
        def flaky(chunk):
            raise RuntimeError("ctranslate2 crashed")
        with self.client(stt=lambda: flaky).websocket_connect("/ws/video") as ws:
            ws.send_json({"type": "auth", "ticket": good_ticket()})
            ws.receive_json()
            self.send_audio(ws, 21)  # 20초가 차면 첫 조각 전사 → 실패(end 뒤에 날 수도 있다)
            ws.send_json({"type": "end"})
            msgs = [ws.receive_json(), ws.receive_json()]
        self.assertIn({"type": "error", "code": "STT_UNAVAILABLE"}, msgs)
        self.assertEqual(msgs[-1]["type"], "done")
        self.assertNotIn("transcript_spans", msgs[-1])
        self.assertEqual(self.transcripts, [])

    def test_send_failure_is_reported(self):
        def fail(r, b):
            raise ObservationSendError("api down")
        with self.client(fail).websocket_connect("/ws/video") as ws:
            self.stream(ws, 3)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "SEND_FAILED"})

    def test_rejected_observations_report_send_failed_without_transcript(self):
        def reject(r, b):
            self.sent.append((r, b))
            return [422]
        with self.client(reject).websocket_connect("/ws/video") as ws:
            self.stream(ws, 3)
            self.send_audio(ws, 2)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "SEND_FAILED"})
            with self.assertRaises(WebSocketDisconnect) as cm:
                ws.receive_json()
            self.assertEqual(cm.exception.code, 1011)
        self.assertEqual(len(self.sent), 1)
        self.assertEqual(self.transcripts, [])

    def test_rejected_transcript_reports_send_failed(self):
        def reject(r, t):
            self.transcripts.append((r, t))
            return 409
        with self.client(transcript_sender=reject).websocket_connect("/ws/video") as ws:
            self.stream(ws, 3)
            self.send_audio(ws, 2)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "SEND_FAILED"})
            with self.assertRaises(WebSocketDisconnect) as cm:
                ws.receive_json()
            self.assertEqual(cm.exception.code, 1011)
        self.assertEqual(len(self.sent), 1)
        self.assertEqual(len(self.transcripts), 1)

    def test_accepted_statuses_report_done(self):
        def accept(r, b):
            self.sent.append((r, b))
            return [202]
        with self.client(accept, transcript_sender=lambda r, t: 201).websocket_connect("/ws/video") as ws:
            self.stream(ws, 3)
            self.send_audio(ws, 2)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "done", "batches": 1, "transcript_spans": 1})


class FakeApi(BaseHTTPRequestHandler):
    replies: list = []
    seen: list = []

    def do_POST(self):  # noqa: N802
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        FakeApi.seen.append((self.path, self.headers.get("Authorization"), body.get("batch_sequence")))
        status, payload = FakeApi.replies.pop(0)
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(json.dumps(payload).encode())

    def log_message(self, format, *args):  # noqa: A002
        pass


class PostBatchesTest(unittest.TestCase):
    def setUp(self):
        FakeApi.seen = []
        self.server = HTTPServer(("127.0.0.1", 0), FakeApi)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.url = f"http://127.0.0.1:{self.server.server_port}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def batches(self, n):
        return [{"batch_sequence": i} for i in range(n)]

    def test_posts_each_batch_with_token(self):
        FakeApi.replies = [(202, {"accepted_sequence": 0, "duplicate": False})] * 2
        self.assertEqual(post_batches(self.url, "t0k", ROUND, self.batches(2)), [202, 202])
        self.assertEqual(FakeApi.seen[0], (f"/internal/v1/rounds/{ROUND}/observations", "Bearer t0k", 0))

    def test_retries_server_error_then_succeeds(self):
        FakeApi.replies = [(503, {}), (202, {"accepted_sequence": 0, "duplicate": False})]
        self.assertEqual(post_batches(self.url, None, ROUND, self.batches(1), sleep=lambda s: None), [202])
        self.assertEqual(len(FakeApi.seen), 2)

    def test_gives_up_after_retries(self):
        FakeApi.replies = [(500, {})] * 3
        with self.assertRaises(ObservationSendError):
            post_batches(self.url, None, ROUND, self.batches(1), retries=2, sleep=lambda s: None)

    def test_stale_revision_stops_remaining_batches(self):
        FakeApi.replies = [(409, {"code": "REVISION_CONFLICT", "message": "old"})]
        self.assertEqual(post_batches(self.url, None, ROUND, self.batches(3)), [409])
        self.assertEqual(len(FakeApi.seen), 1)

    def test_posts_transcript(self):
        FakeApi.replies = [(503, {}), (201, {"transcript_revision_id": ROUND, "duplicate": False})]
        payload = {"stream_id": STREAM, "spans": []}
        self.assertEqual(post_transcript(self.url, "t0k", ROUND, payload, sleep=lambda s: None), 201)
        self.assertEqual(FakeApi.seen[-1], (f"/internal/v1/rounds/{ROUND}/transcripts", "Bearer t0k", None))

    def test_transcript_conflict_is_returned_not_retried(self):
        FakeApi.replies = [(409, {"code": "REVISION_CONFLICT", "message": "old"})]
        self.assertEqual(post_transcript(self.url, None, ROUND, {"spans": []}), 409)
        self.assertEqual(len(FakeApi.seen), 1)


class StoredMp4ScheduleTest(unittest.TestCase):
    """Video observation runs beside transcription but yields the CPU to the transcription model."""

    MEDIA = "6f1d2a4e-0b5c-4d7e-9f80-1a2b3c4d5e6f"

    def setUp(self):
        self.events = []
        self.models = tempfile.TemporaryDirectory()
        settings = Settings(SECRET, "http://api.test", "t0k", Path(self.models.name), auth_timeout_s=1.0)
        self.app = create_app(settings, FakeAnalyzer, lambda r, b: self.events.append("batches sent"),
                              lambda: fake_transcribe, lambda r, t: self.events.append("transcript sent"))
        self.video_started = threading.Event()
        self.model_started = threading.Event()

    def tearDown(self):
        self.models.cleanup()

    def analyze(self, transcribe):
        def observe(path, claims, analyze, may_run):
            self.video_started.set()
            self.assertTrue(self.model_started.wait(2))  # the next frame comes after the model step began
            may_run.wait()
            self.events.append("video frame")
            return [{"batch": 1}]

        claims = {"round_id": ROUND, "stream_id": STREAM, "input_revision": 1, "exp": 4_000_000_000,
                  "media_id": self.MEDIA}
        with mock.patch("app.service.recorded.save_original"), mock.patch("app.service.recorded.check_original"), \
                mock.patch("app.service.recorded.transcribe_file", transcribe), \
                mock.patch("app.service.recorded.observe_file", observe), \
                TestClient(self.app).websocket_connect("/ws/video") as ws:
            ws.send_json({"type": "auth", "ticket": ticket.sign(claims, SECRET)})
            self.assertEqual(ws.receive_json(), {"type": "ready"})
            return ws.receive_json()

    def test_video_runs_beside_transcription_and_waits_for_its_model_step(self):
        def transcribe(path, claims, engine, video_may_run):
            video_may_run.clear()
            self.model_started.set()
            try:
                self.assertTrue(self.video_started.wait(2))
                time.sleep(0.05)
                self.events.append("model done")
            finally:
                video_may_run.set()
            return {"spans": [{"sequence": 0}]}

        self.assertEqual(self.analyze(transcribe), {"type": "done", "batches": 1, "transcript_spans": 1})
        self.assertLess(self.events.index("model done"), self.events.index("video frame"))
        self.assertEqual(self.events[-1], "batches sent")

    def test_failed_transcript_reports_invalid_mp4(self):
        def transcribe(path, claims, engine, video_may_run):
            self.model_started.set()
            raise InvalidRecording("No audio samples")

        self.assertEqual(self.analyze(transcribe), {"type": "error", "code": "INVALID_MP4"})
        self.assertNotIn("transcript sent", self.events)
        self.assertNotIn("batches sent", self.events)

    def test_recording_without_speech_still_sends_observations(self):
        def transcribe(path, claims, engine, video_may_run):
            self.model_started.set()
            return {"spans": []}

        self.assertEqual(self.analyze(transcribe), {"type": "done", "batches": 1, "transcript_spans": 0})
        self.assertIn("transcript sent", self.events)
        self.assertEqual(self.events[-1], "batches sent")


if __name__ == "__main__":
    unittest.main()


class SlowAnalyzer(FakeAnalyzer):
    """첫 프레임에서 release 가 될 때까지 멈춘다(분석이 10fps 를 못 따라가는 상황)."""

    def __init__(self):
        super().__init__()
        self.entered = threading.Event()
        self.release = threading.Event()
        self.seen: list[int] = []

    def __call__(self, data, rot, ms):
        self.seen.append(ms)
        self.entered.set()
        self.release.wait(5)
        return row(ms / 1000)


class LiveLoadTest(unittest.TestCase):
    """12-23 운영 VM 4명 동시: 분석이 밀리면 받기가 멈춰 pong 을 못 읽고 1011 로 끊겼다(perf-01-load.md)."""

    def setUp(self):
        self.sent = []
        self.analyzers = []
        self.models = tempfile.TemporaryDirectory()
        self.addCleanup(self.models.cleanup)

    def client(self, make=None, max_live_streams=3, sender=None):
        settings = Settings(SECRET, None, None, Path(self.models.name), auth_timeout_s=1.0,
                            max_live_streams=max_live_streams)

        def default():
            a = FakeAnalyzer()
            self.analyzers.append(a)
            return a
        return TestClient(create_app(settings, make or default, sender or (lambda r, b: self.sent.append((r, b))),
                                     lambda: fake_transcribe, lambda r, t: None))

    def auth(self, ws):
        ws.send_json({"type": "auth", "ticket": good_ticket()})
        return ws.receive_json()

    def test_slow_analysis_drops_old_frames_and_keeps_reading(self):
        slow = SlowAnalyzer()
        with self.client(lambda: slow).websocket_connect("/ws/video") as ws:
            self.assertEqual(self.auth(ws), {"type": "ready"})
            ws.send_text(header(0, 0))
            ws.send_bytes(b"jpeg")
            self.assertTrue(slow.entered.wait(2))
            for i in range(1, 50):
                ws.send_text(header(i, i * 100))
                ws.send_bytes(b"jpeg")
            ws.send_bytes(b"no header")
            # 첫 프레임 분석이 멈춘 동안에도 뒤 메시지를 읽어 오류를 바로 돌려준다
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "NO_HEADER"})
            self.assertFalse(slow.release.is_set())
            slow.release.set()
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "done", "batches": 1})
        # 기다리던 프레임은 최근 PENDING_FRAMES(2)장만 남고, 순서와 capture_ms 는 그대로다
        self.assertEqual(slow.seen, [0, 4800, 4900])
        self.assertTrue(slow.closed)
        (_, batches), = self.sent
        quality = batches[-1]["quality"]
        self.assertTrue(quality)
        for q in quality:
            self.assertIn("FRAME_DROPPED", q["quality_flags"])
            self.assertEqual(q["valid_intervals"][0], [0, 100])  # 버린 4.7초는 관측 구간이 아니다

    def test_unreadable_jpeg_from_worker_is_reported_before_done(self):
        class Picky(FakeAnalyzer):
            def __call__(self, data, rot, ms):
                if data == b"bad!":
                    raise FrameError("BAD_JPEG", "디코드 실패")
                return row(ms / 1000)
        with self.client(Picky).websocket_connect("/ws/video") as ws:
            self.auth(ws)
            ws.send_text(header(0, 0))
            ws.send_bytes(b"bad!")
            ws.send_json({"type": "end"})
            msgs = [ws.receive_json(), ws.receive_json()]
        self.assertEqual(msgs, [{"type": "error", "code": "BAD_JPEG"}, {"type": "done", "batches": 1}])

    def test_analyzer_crash_still_closes_analyzer(self):
        class Crash(FakeAnalyzer):
            def __call__(self, data, rot, ms):
                raise RuntimeError("mediapipe crashed")
        made = []

        def make():
            made.append(Crash())
            return made[-1]
        c = self.client(make, max_live_streams=1)
        with self.assertRaises(RuntimeError):
            with c.websocket_connect("/ws/video") as ws:
                self.auth(ws)
                ws.send_text(header(0, 0))
                ws.send_bytes(b"jpeg")
                ws.send_text(header(1, 100))
                ws.send_bytes(b"jpeg")
                ws.receive_json()
        self.assertTrue(made[0].closed)
        self.assertEqual(self.sent, [])
        self.assert_slot_free(c)  # 예외로 끝나도 자리를 돌려준다

    def assert_slot_free(self, c):
        with c.websocket_connect("/ws/video") as ws:
            self.assertEqual(self.auth(ws), {"type": "ready"})

    def busy(self, c):
        with c.websocket_connect("/ws/video") as ws:
            self.assertEqual(self.auth(ws), {"type": "error", "code": "SERVER_BUSY"})
            with self.assertRaises(WebSocketDisconnect) as cm:
                ws.receive_json()
            self.assertEqual(cm.exception.code, 1013)

    def test_cap_rejects_extra_stream_before_ready_and_frees_on_end(self):
        c = self.client(max_live_streams=2)
        with c.websocket_connect("/ws/video") as a, c.websocket_connect("/ws/video") as b:
            self.assertEqual(self.auth(a), {"type": "ready"})
            self.assertEqual(self.auth(b), {"type": "ready"})
            self.busy(c)
            self.assertEqual(len(self.analyzers), 2)  # 거절한 연결은 추론기를 만들지 않는다
            a.send_json({"type": "end"})
            self.assertEqual(a.receive_json()["type"], "done")
            self.assert_slot_free(c)
            b.send_json({"type": "end"})
            b.receive_json()

    def test_cap_frees_slot_on_disconnect_send_failure_and_broken_analyzer(self):
        c = self.client(max_live_streams=1)
        with c.websocket_connect("/ws/video") as ws:  # 녹화 중 끊김
            self.auth(ws)
            ws.close(1001)
            for _ in range(200):
                if self.sent:
                    break
                time.sleep(0.01)
        self.assert_slot_free(c)

        def fail(r, b):
            raise ObservationSendError("api down")
        c = self.client(max_live_streams=1, sender=fail)
        with c.websocket_connect("/ws/video") as ws:
            self.auth(ws)
            ws.send_json({"type": "end"})
            self.assertEqual(ws.receive_json(), {"type": "error", "code": "SEND_FAILED"})
        self.assert_slot_free(c)

        tries = []

        def flaky():
            tries.append(1)
            if len(tries) == 1:
                raise OSError("libEGL.so.1")
            return FakeAnalyzer()
        c = self.client(flaky, max_live_streams=1)
        with c.websocket_connect("/ws/video") as ws:
            self.assertEqual(self.auth(ws), {"type": "error", "code": "ANALYZER_UNAVAILABLE"})
        self.assert_slot_free(c)

    def test_mp4_path_is_not_counted(self):
        c = self.client(max_live_streams=1)
        mp4 = ticket.sign({"round_id": ROUND, "stream_id": STREAM, "input_revision": 1,
                           "media_id": "00000000-0000-4000-8000-0000000000e1",
                           "exp": 4_000_000_000}, SECRET)
        with c.websocket_connect("/ws/video") as live:
            self.assertEqual(self.auth(live), {"type": "ready"})
            with c.websocket_connect("/ws/video") as ws:
                ws.send_json({"type": "auth", "ticket": mp4})
                # api 설정이 없는 테스트라 분석기 없음으로 끝나지만 SERVER_BUSY 는 아니다
                self.assertEqual(ws.receive_json(), {"type": "error", "code": "ANALYZER_UNAVAILABLE"})
            live.send_json({"type": "end"})
            live.receive_json()

    def test_max_live_streams_from_env(self):
        with mock.patch.dict("os.environ", {}, clear=False) as env:
            env.pop("MAX_LIVE_STREAMS", None)
            self.assertEqual(Settings.from_env().max_live_streams, 3)
            env["MAX_LIVE_STREAMS"] = "5"
            self.assertEqual(Settings.from_env().max_live_streams, 5)
            env["MAX_LIVE_STREAMS"] = "0"
            with self.assertRaises(ValueError):
                Settings.from_env()
