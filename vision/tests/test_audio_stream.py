import sys
import unittest
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # vision/

from app.service.audio import MAX_AUDIO_MS, AudioStream, transcript_payload  # noqa: E402
from app.service.session import FrameError  # noqa: E402
from app.stt.chunker import Segment  # noqa: E402
from tests.test_stream_session import STREAM  # noqa: E402

RATE = 16000


def pcm(seconds: float, value: int = 1000) -> bytes:
    return np.full(int(seconds * RATE), value, dtype="<i2").tobytes()


def audio_header(seq: int, ms: int, data: bytes, **over) -> dict:
    h = {"type": "audio", "stream_id": STREAM, "sequence": seq, "capture_ms": ms,
         "sample_rate": 16000, "channels": 1, "byte_count": len(data)}
    h.update(over)
    return h


class AudioStreamTest(unittest.TestCase):
    def setUp(self):
        self.calls = []

        def transcribe(chunk):
            self.calls.append(len(chunk))
            return [(0.0, 1.0, "말")]
        self.a = AudioStream(STREAM, transcribe)

    def send(self, seq, ms, data):
        self.a.accept_header(audio_header(seq, ms, data))
        return self.a.accept_pcm(data)

    def test_rejects_bad_headers(self):
        data = pcm(1)
        for over, code in (({"stream_id": "other"}, "STREAM_MISMATCH"), ({"sample_rate": 48000}, "BAD_HEADER"),
                           ({"channels": 2}, "BAD_HEADER"), ({"byte_count": 3}, "BAD_HEADER"),
                           ({"byte_count": 200_000}, "FRAME_TOO_LARGE"), ({"capture_ms": -1}, "BAD_HEADER")):
            with self.subTest(over=over), self.assertRaises(FrameError) as cm:
                self.a.accept_header(audio_header(0, 0, data, **over))
            self.assertEqual(cm.exception.code, code)

    def test_sequence_must_grow_and_size_must_match(self):
        self.send(0, 0, pcm(1))
        with self.assertRaises(FrameError) as cm:
            self.a.accept_header(audio_header(0, 1000, pcm(1)))
        self.assertEqual(cm.exception.code, "OUT_OF_ORDER")
        self.a.accept_header(audio_header(1, 1000, pcm(1)))
        with self.assertRaises(FrameError) as cm:
            self.a.accept_pcm(pcm(0.5))
        self.assertEqual(cm.exception.code, "SIZE_MISMATCH")
        with self.assertRaises(FrameError) as cm:
            self.a.accept_pcm(pcm(1))
        self.assertEqual(cm.exception.code, "NO_HEADER")

    def test_gap_is_filled_with_silence_and_overlap_is_dropped(self):
        self.assertEqual(len(self.send(0, 0, pcm(1))), RATE)
        gap = self.send(1, 1500, pcm(1))  # 0.5초 빠짐
        self.assertEqual(len(gap), int(1.5 * RATE))
        self.assertTrue(np.all(gap[:RATE // 2] == 0))
        overlap = self.send(2, 2000, pcm(1))  # 0.5초 겹침
        self.assertEqual(len(overlap), RATE // 2)
        self.assertEqual(self.a.position, 3 * RATE)

    def test_audio_after_five_minutes_is_dropped(self):
        kept = self.send(0, MAX_AUDIO_MS - 500, pcm(1))
        self.assertEqual(self.a.position, MAX_AUDIO_MS * RATE // 1000)
        self.assertTrue(self.a.truncated)
        self.assertEqual(len(self.send(1, MAX_AUDIO_MS + 1000, pcm(1))), 0)
        self.assertGreater(len(kept), 0)

    def test_feed_and_finish_run_chunks(self):
        for i in range(25):
            self.a.feed(self.send(i, i * 1000, pcm(1)))
        self.assertEqual(len(self.calls), 1)  # 20초 조각 하나
        segments = self.a.finish()
        self.assertEqual(len(self.calls), 2)  # 남은 조각
        self.assertEqual([s.text for s in segments], ["말", "말"])


class TranscriptPayloadTest(unittest.TestCase):
    def test_sorts_sanitizes_and_numbers(self):
        segs = [Segment(5000, 6000, " 둘 "), Segment(0, 1000, "하나"), Segment(7000, 7000, "길이0"),
                Segment(8000, 9000, "  "), Segment(299_900, 301_000, "끝"), Segment(300_000, 300_500, "넘침")]
        p = transcript_payload(segs, STREAM, 2, "m")
        self.assertEqual((p["schema_version"], p["input_revision"], p["stream_id"], p["model_version"]),
                         ("1", 2, STREAM, "m"))
        self.assertEqual([(s["sequence"], s["start_ms"], s["end_ms"], s["text"]) for s in p["spans"]],
                         [(0, 0, 1000, "하나"), (1, 5000, 6000, "둘"), (2, 7000, 7001, "길이0"),
                          (3, 299_900, 300_000, "끝")])

    def test_end_is_clipped_to_received_audio(self):
        p = transcript_payload([Segment(88_000, 91_830, "끝"), Segment(90_000, 90_400, "밖")], STREAM, 1,
                               received_ms=90_000)
        self.assertEqual([(s["start_ms"], s["end_ms"]) for s in p["spans"]], [(88_000, 90_000)])


if __name__ == "__main__":
    unittest.main()
