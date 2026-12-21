import tempfile
import unittest
from hashlib import sha256
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

import av
import numpy as np

from app.service.audio import RECORDED_MODEL_VERSION, RECOVERED_MODEL_VERSION, SAMPLE_RATE
from app.service.audio import WhisperEngine
from app.service.progressive import ProgressiveMp4, UploadNotConfirmed
import threading

from app.service.recorded import InvalidRecording, check_original, observe_file, prefetched, transcribe_file
from tests.test_nonverbal_observe import row

CLAIMS = {"round_id": "test-round", "stream_id": "test-stream", "input_revision": 1}


def write_mp4(path, audio=True):
    with av.open(str(path), "w", format="mp4") as output:
        video = output.add_stream("libx264", rate=5)
        video.width, video.height, video.pix_fmt = 32, 32, "yuv420p"
        sound = output.add_stream("aac", rate=16_000) if audio else None
        for index in range(3):
            frame = av.VideoFrame.from_ndarray(np.zeros((32, 32, 3), dtype=np.uint8), format="rgb24")
            frame.pts = index
            output.mux(video.encode(frame))
        output.mux(video.encode(None))
        if sound:
            frame = av.AudioFrame.from_ndarray(np.full((1, 9_600), 1_000, dtype=np.int16),
                                              format="s16", layout="mono")
            frame.sample_rate = 16_000
            frame.pts = 0
            output.mux(sound.encode(frame))
            output.mux(sound.encode(None))


class RecordedMp4Test(unittest.TestCase):
    def test_progressive_readers_share_exact_chunks_and_require_commit_hash(self):
        data = b"test bytes"
        source = ProgressiveMp4("http://unused", "test", {
            "round_id": "r", "media_id": "m", "input_revision": 1, "upload_bytes": len(data), "chunk_bytes": 5,
        })
        chunks = [data[:5], data[5:]]
        headers = {"X-Original-Bytes": str(len(data)), "X-Original-SHA256": sha256(data).hexdigest()}
        with patch.object(source, "_get", side_effect=lambda i, size=0: (chunks[i], {}) if i >= 0 else (b"", headers)) as fetch:
            with source.reader() as first, source.reader() as second:
                self.assertEqual(first.read(8), data[:5])
                fetch.assert_called_once_with(0, 5)
                self.assertEqual(second.seek(-3, 2), len(data) - 3)
                self.assertEqual(second.read(3), data[-3:])
                self.assertEqual(first.read(), data[5:])
            source.confirm()
            self.assertEqual(fetch.call_count, 3)
            headers["X-Original-SHA256"] = "different"
            with self.assertRaises(UploadNotConfirmed):
                source.confirm()

    def test_pyav_reads_a_seekable_chunk_source(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "answer.mp4"
            write_mp4(file)
            data = file.read_bytes()
            source = ProgressiveMp4("http://unused", "test", {
                "round_id": "r", "media_id": "m", "input_revision": 1, "upload_bytes": len(data), "chunk_bytes": 513,
            })
            with patch.object(source, "_get", side_effect=lambda i, size: (data[i * 513:i * 513 + size], {})):
                check_original(source.reader)
                transcript = transcribe_file(source.reader, CLAIMS, lambda samples: [(0, 0.1, "답변")])
                self.assertEqual(transcript["spans"][0]["text"], "답변")

    def test_recording_retries_only_untranscribed_voice_with_original_timestamps(self):
        engine = WhisperEngine.__new__(WhisperEngine)
        engine.recorded_model = Mock()
        engine.recorded_model.transcribe.side_effect = [
            ([SimpleNamespace(start=0.0, end=1.0, text="첫 답변")], None),
            ([SimpleNamespace(start=4.2, end=6.5, text="빠진 답변")], None),
        ]
        audio = np.full(8 * SAMPLE_RATE, 0.01, dtype=np.float32)
        voice = [{"start": 0, "end": SAMPLE_RATE}, {"start": 4 * SAMPLE_RATE, "end": 6 * SAMPLE_RATE}]
        with patch("faster_whisper.vad.get_speech_timestamps", return_value=voice):
            spans, version = engine.transcribe_recording(audio)
        self.assertEqual(spans, [(0.0, 1.0, "첫 답변"), (4.2, 6.0, "빠진 답변")])
        self.assertEqual(version, RECOVERED_MODEL_VERSION)
        primary, request = engine.recorded_model.transcribe.call_args_list
        self.assertFalse(primary.kwargs["without_timestamps"])
        self.assertEqual(request.kwargs["clip_timestamps"], [{"start": 4, "end": 6}])
        retry_audio = request.args[0]
        np.testing.assert_array_equal(retry_audio[:4 * SAMPLE_RATE], audio[:4 * SAMPLE_RATE])
        self.assertGreater(float(retry_audio.max()), float(audio.max()))

    def test_silence_does_not_trigger_model_inference(self):
        engine = WhisperEngine.__new__(WhisperEngine)
        engine.recorded_model = Mock()
        with patch("faster_whisper.vad.get_speech_timestamps", return_value=[]):
            self.assertEqual(engine.transcribe_recording(np.zeros(SAMPLE_RATE)), ([], RECORDED_MODEL_VERSION))
        engine.recorded_model.transcribe.assert_not_called()

    def test_decodes_the_audio_and_video_to_existing_contracts(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "answer.mp4"
            write_mp4(file)
            check_original(file)

            def transcribe(samples):
                self.assertGreaterEqual(len(samples), 9_600)
                return [(0.05, 0.5, "한국어 답변")]

            times = []

            def analyze(_jpeg, _rotation, timestamp):
                times.append(timestamp)
                return row(timestamp / 1_000)

            transcript = transcribe_file(file, CLAIMS, transcribe)
            observations = observe_file(file, CLAIMS, analyze)
            self.assertEqual(transcript["spans"], [
                {"sequence": 0, "start_ms": 50, "end_ms": 500, "text": "한국어 답변"},
            ])
            self.assertEqual(times, [0, 200, 400])
            self.assertTrue(observations[-1]["quality"])

    def test_recording_without_speech_gives_empty_transcript(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "answer.mp4"
            write_mp4(file)
            transcript = transcribe_file(file, CLAIMS, lambda samples: [])
            self.assertEqual(transcript["spans"], [])
            self.assertEqual((transcript["stream_id"], transcript["input_revision"]), ("test-stream", 1))

    def test_video_waits_while_paused_and_resumes_in_order(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "answer.mp4"
            write_mp4(file)
            times = []
            may_run = threading.Event()
            worker = threading.Thread(target=observe_file, args=(file, CLAIMS,
                                      lambda _jpeg, _rotation, ms: times.append(ms) or row(ms / 1_000), may_run))
            worker.start()
            worker.join(0.3)
            self.assertEqual(times, [])
            may_run.set()
            worker.join(5)
            self.assertFalse(worker.is_alive())
            self.assertEqual(times, [0, 200, 400])

    def test_transcription_pauses_video_only_for_the_model_step(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "answer.mp4"
            write_mp4(file)
            may_run = threading.Event()
            may_run.set()
            seen = []

            def transcribe(samples):
                seen.append(may_run.is_set())
                return [(0.05, 0.5, "답변")]

            transcribe_file(file, CLAIMS, transcribe, may_run)
            self.assertEqual(seen, [False])
            self.assertTrue(may_run.is_set())

            def broken(samples):
                raise RuntimeError("model failed")

            with self.assertRaises(RuntimeError):
                transcribe_file(file, CLAIMS, broken, may_run)
            self.assertTrue(may_run.is_set())

    def test_rejects_video_without_audio(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "silent.mp4"
            write_mp4(file, audio=False)
            with self.assertRaises(InvalidRecording):
                check_original(file)


class PrefetchTest(unittest.TestCase):
    def test_keeps_order_and_hands_producer_errors_to_the_consumer(self):
        self.assertEqual(list(prefetched(range(100), size=3)), list(range(100)))

        def broken():
            yield 1
            raise InvalidRecording("bad frame")

        with self.assertRaises(InvalidRecording):
            list(prefetched(broken()))

    def test_closing_early_stops_the_decode_thread(self):
        produced = []

        def endless():
            while True:
                produced.append(len(produced))
                yield produced[-1]

        frames = prefetched(endless(), size=2)
        self.assertEqual(next(frames), 0)
        frames.close()
        self.assertFalse(any(t.name == "mp4-decode" for t in threading.enumerate()))
        self.assertLess(len(produced), 10)
