import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

import av
import numpy as np

from app.service.audio import RECORDED_MODEL_VERSION, RECOVERED_MODEL_VERSION, SAMPLE_RATE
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
    def test_recording_retries_only_untranscribed_voice_with_original_timestamps(self):
        engine = WhisperEngine.__new__(WhisperEngine)
        engine.recorded_model = Mock()
        engine.recorded_model.transcribe.return_value = ([SimpleNamespace(start=0.0, end=1.0, text="첫 답변")], None)
        engine.recovery_model = Mock()
        engine.recovery_model.transcribe.return_value = ([SimpleNamespace(start=4.2, end=6.5, text="빠진 답변")], None)
        audio = np.full(8 * SAMPLE_RATE, 0.01, dtype=np.float32)
        voice = [{"start": 0, "end": SAMPLE_RATE}, {"start": 4 * SAMPLE_RATE, "end": 6 * SAMPLE_RATE}]
        with patch("faster_whisper.vad.get_speech_timestamps", return_value=voice):
            spans, version = engine.transcribe_recording(audio)
        self.assertEqual(spans, [(0.0, 1.0, "첫 답변"), (4.2, 6.0, "빠진 답변")])
        self.assertEqual(version, RECOVERED_MODEL_VERSION)
        self.assertFalse(engine.recorded_model.transcribe.call_args.kwargs["without_timestamps"])
        engine.recovery_model.transcribe.assert_called_once()
        request = engine.recovery_model.transcribe.call_args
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

    def test_rejects_video_without_audio(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "silent.mp4"
            write_mp4(file, audio=False)
            with self.assertRaises(InvalidRecording):
                check_original(file)
