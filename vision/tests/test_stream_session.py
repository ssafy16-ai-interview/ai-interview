import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # vision/

from app.service import ticket  # noqa: E402
from app.service.session import (BATCH_MAX_EVENTS, FrameError, StreamSession,  # noqa: E402
                                 to_batches)
from tests.test_nonverbal_observe import row  # noqa: E402

ROUND = "00000000-0000-4000-8000-0000000000b1"
STREAM = "00000000-0000-4000-8000-0000000000d1"
SECRET = b"test-secret"


def header(seq, capture_ms, n=4, **kw):
    h = {"type": "frame", "stream_id": STREAM, "sequence": seq, "capture_ms": capture_ms,
         "width": 640, "height": 480, "rotation_deg": 0, "byte_count": n}
    h.update(kw)
    return json.dumps(h)


def fake_analyze(yaw_at):
    """capture_ms → 고개 각도. 실제 추론 대신 frame_row 모양의 값을 돌려준다."""
    return lambda data, rot, ms: row(ms / 1000, yaw=yaw_at(ms))


class TicketTest(unittest.TestCase):
    def claims(self, **kw):
        c = {"round_id": ROUND, "stream_id": STREAM, "input_revision": 1, "exp": 2_000_000_000}
        c.update(kw)
        return c

    def test_roundtrip(self):
        self.assertEqual(ticket.verify(ticket.sign(self.claims(), SECRET), SECRET, now=0)["stream_id"], STREAM)

    def test_rejects_tampered_expired_and_missing_secret(self):
        t = ticket.sign(self.claims(), SECRET)
        mac = t.split(".")[1]
        forged = ticket.sign(self.claims(input_revision=9), b"other").split(".")[0] + "." + mac
        for bad in (forged, t + "x", "garbage"):
            with self.assertRaises(ticket.TicketError):
                ticket.verify(bad, SECRET, now=0)
        with self.assertRaises(ticket.TicketError):
            ticket.verify(ticket.sign(self.claims(exp=10), SECRET), SECRET, now=11)
        with self.assertRaises(ticket.TicketError):  # 비밀값 누락이 '통과'가 되면 안 된다
            ticket.verify(t, b"", now=0)
        with self.assertRaises(ticket.TicketError):
            ticket.verify(ticket.sign(self.claims(round_id="r1"), SECRET), SECRET, now=0)


class StreamSessionTest(unittest.TestCase):
    def session(self, yaw_at=lambda ms: 0.0):
        return StreamSession(ROUND, STREAM, 2, fake_analyze(yaw_at))

    def test_frames_become_contract_batches(self):
        # 0~3초 정면(기준값), 4~6초 yaw 30° → HEAD_TURN 하나
        s = self.session(lambda ms: 30.0 if 4000 <= ms < 6000 else 0.0)
        for i in range(80):
            s.accept_header(header(i, i * 100))
            s.accept_jpeg(b"jpeg")
        batches = s.finish()
        self.assertEqual(len(batches), 1)
        b = batches[0]
        self.assertEqual(set(b), {"schema_version", "input_revision", "stream_id", "batch_sequence",
                                  "events", "quality"})
        self.assertEqual((b["schema_version"], b["input_revision"], b["stream_id"]), ("1", 2, STREAM))
        self.assertIn("HEAD_TURN", [e["type"] for e in b["events"]])
        self.assertTrue(b["quality"])
        self.assertNotIn("FRAME_DROPPED", b["quality"][0]["quality_flags"])

    def test_skipped_sequence_marks_frame_dropped(self):
        s = self.session()
        for seq in (0, 1, 5, 6):
            s.accept_header(header(seq, seq * 100))
            s.accept_jpeg(b"jpeg")
        self.assertEqual(s.dropped, 3)
        self.assertIn("FRAME_DROPPED", s.finish()[-1]["quality"][0]["quality_flags"])

    def feed(self, frames, analyzed):
        """frames 장을 받고, analyzed(i) 가 거짓인 프레임은 _FrameWorker 처럼 분석하지 않고 버린다."""
        s = self.session()
        for i in range(frames):
            s.accept_header(header(i, i * 100))
            frame = s.take_jpeg(b"jpeg")
            if analyzed(i):
                s.analyze_frame(frame)
            else:
                s.skipped += 1
        return s

    def test_server_skipped_frames_count_apart_and_lower_fps(self):
        # 분석이 밀려 서버가 버린 프레임(skipped)은 순번 틈(dropped)과 따로 센다. 행이 없으니 관측한 것으로 치지 않는다
        full = self.feed(100, lambda i: True)
        s = self.feed(100, lambda i: i % 4 == 0)  # 2.5fps 로만 분석
        self.assertEqual((s.dropped, s.skipped, len(s.rows)), (0, 75, 25))
        q_full, q = full.finish()[-1]["quality"][0], s.finish()[-1]["quality"][0]
        self.assertNotIn("FRAME_DROPPED", q_full["quality_flags"])
        # 1초 이하 틈은 잇지만(DROPPED_GAP_S) 유효 fps 가 실제 분석한 만큼으로 내려가 LOW_FPS 가 붙는다
        self.assertIn("FRAME_DROPPED", q["quality_flags"])
        self.assertIn("LOW_FPS", q["quality_flags"])
        self.assertLess(q["effective_fps"], 5.0)

    def test_long_server_skip_is_cut_from_valid_intervals(self):
        s = self.feed(100, lambda i: not 30 <= i < 60)  # 3초 동안 분석 못 함
        q = s.finish()[-1]["quality"][0]
        self.assertEqual(q["valid_intervals"], [[0, 3000], [6000, 10000]])
        self.assertIn("FRAME_DROPPED", q["quality_flags"])

    def test_unreadable_jpeg_is_counted_and_flagged(self):
        def analyze(data, rot, ms):
            if data == b"bad!":
                raise FrameError("BAD_JPEG", "디코드 실패")
            return row(ms / 1000)
        s = StreamSession(ROUND, STREAM, 2, analyze)
        for i, data in enumerate((b"jpeg", b"bad!", b"jpeg")):
            s.accept_header(header(i, i * 100))
            frame = s.take_jpeg(data)
            if data == b"bad!":
                with self.assertRaises(FrameError):
                    s.analyze_frame(frame)
            else:
                s.analyze_frame(frame)
        self.assertEqual((s.dropped, s.unreadable, len(s.rows)), (0, 1, 2))
        self.assertIn("FRAME_DROPPED", s.finish()[-1]["quality"][0]["quality_flags"])

    def test_rejects_bad_frames(self):
        s = self.session()
        cases = [
            ("BAD_HEADER", header(0, 0, type="audio")),
            ("STREAM_MISMATCH", header(0, 0, stream_id=ROUND)),
            ("FRAME_TOO_LARGE", header(0, 0, n=256 * 1024 + 1)),
            ("BAD_HEADER", header(0, 0, width=1280)),
            ("BAD_HEADER", header(0, 0, rotation_deg=45)),
            ("BAD_HEADER", header(0, 0, sequence=True)),
            ("BAD_HEADER", "{not json"),
        ]
        for code, text in cases:
            with self.subTest(code=code, text=text):
                with self.assertRaises(FrameError) as cm:
                    s.accept_header(text)
                self.assertEqual(cm.exception.code, code)
        with self.assertRaises(FrameError) as cm:
            s.accept_jpeg(b"x")
        self.assertEqual(cm.exception.code, "NO_HEADER")
        s.accept_header(header(3, 300))
        with self.assertRaises(FrameError) as cm:
            s.accept_jpeg(b"too long")
        self.assertEqual(cm.exception.code, "SIZE_MISMATCH")
        s.accept_header(header(3, 300))
        s.accept_jpeg(b"jpeg")
        for text in (header(3, 400), header(4, 200)):
            with self.assertRaises(FrameError) as cm:
                s.accept_header(text)
            self.assertEqual(cm.exception.code, "OUT_OF_ORDER")

    def test_finish_logs_gaze_numbers_only(self):
        s = self.session()
        for i in range(40):
            s.accept_header(header(i, i * 100))
            s.accept_jpeg(b"jpeg")
        with self.assertLogs("uvicorn.error.observe", "INFO") as logs:
            s.finish()
        self.assertEqual(len(logs.output), 1)
        self.assertIn(f"gaze round={ROUND} frames=40 max_abs_h=0.0", logs.output[0])
        self.assertIn("longest_off_s=0.0 far_excluded_frames=0 events=0", logs.output[0])

    def test_no_frames_still_sends_one_batch(self):
        self.assertEqual(self.session().finish(),
                         [{"schema_version": "1", "input_revision": 2, "stream_id": STREAM,
                           "batch_sequence": 0, "events": [], "quality": []}])


class ToBatchesTest(unittest.TestCase):
    def ev(self, start):
        return {"type": "SMILE", "start_ms": start, "end_ms": start + 500, "measurements": {}}

    def test_splits_by_window_and_count_quality_on_last(self):
        events = [self.ev(0), self.ev(9_999), self.ev(10_000)] + [self.ev(20_000)] * (BATCH_MAX_EVENTS + 1)
        q = [{"metric_key": "SMILE", "valid_intervals": [[0, 30_000]], "effective_fps": 10.0, "quality_flags": []}]
        batches = to_batches(events, q, STREAM, 1)
        self.assertEqual([len(b["events"]) for b in batches], [2, 1, BATCH_MAX_EVENTS, 1])
        self.assertEqual([b["batch_sequence"] for b in batches], [0, 1, 2, 3])
        self.assertEqual([bool(b["quality"]) for b in batches], [False, False, False, True])


if __name__ == "__main__":
    unittest.main()
