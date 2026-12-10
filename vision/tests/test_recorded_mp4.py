import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock

import av
import numpy as np

from app.service.audio import RECORDED_MODEL_VERSION, SHORT_RECORDING_MAX_SAMPLES, SHORT_RECORDING_MODEL_VERSION
from app.service.audio import WhisperEngine
from app.service.recorded import InvalidRecording, check_original, observe_file, transcribe_file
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
    def test_short_and_long_recordings_report_the_model_used(self):
        engine = WhisperEngine.__new__(WhisperEngine)
        segment = SimpleNamespace(start=0.0, end=1.0, text="답변")
        engine.short_recording_model = Mock()
        engine.recorded_model = Mock()
        for model in (engine.short_recording_model, engine.recorded_model):
            model.transcribe.return_value = ([segment], None)

        short = np.zeros(SHORT_RECORDING_MAX_SAMPLES, dtype=np.float32)
        long = np.zeros(SHORT_RECORDING_MAX_SAMPLES + 1, dtype=np.float32)
        self.assertEqual(engine.transcribe_recording(short), ([(0.0, 1.0, "답변")], SHORT_RECORDING_MODEL_VERSION))
        self.assertEqual(engine.transcribe_recording(long), ([(0.0, 1.0, "답변")], RECORDED_MODEL_VERSION))
        for model in (engine.short_recording_model, engine.recorded_model):
            self.assertFalse(model.transcribe.call_args.kwargs["without_timestamps"])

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

    def test_rejects_video_without_audio(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "silent.mp4"
            write_mp4(file, audio=False)
            with self.assertRaises(InvalidRecording):
                check_original(file)
