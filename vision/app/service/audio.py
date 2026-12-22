"""녹화 중 음성 → 20초 조각 STT → 전사 구간 (DECISIONS 12-07 「녹화 중 20초 조각 전사」).

음성 형식: contracts/realtime/video-frame.schema.json 의 AudioHeader + PCM s16le 16kHz mono 바이너리.
검사·시간 맞춤(accept_header·accept_pcm)은 가볍고, 전사(feed·finish)는 무거워 따로 부른다.
그래서 WebSocket 은 받기를 멈추지 않고, 전사는 스트림마다 작업자 하나가 차례로 한다(app/main.py).
"""

from __future__ import annotations

from functools import cached_property
from pathlib import Path

import numpy as np

from app.service.session import FrameError
from app.stt.chunker import ChunkedTranscriber, Segment, TranscribeFn

SAMPLE_RATE = 16000
MAX_AUDIO_BYTES = 128 * 1024
MAX_AUDIO_MS = 300_000  # 녹화 최대 5분. transcript_spans.end_ms 제약과 같다
MAX_SAMPLES = MAX_AUDIO_MS * SAMPLE_RATE // 1000

# docs/research/perf-01-load.md: small int8 CPU, 4스레드. 버전은 받는 모델 커밋으로 고정한다
MODEL_SIZE = "small"
MODEL_REVISION = "536b0662742c02347bc0e980a01041f333bce120"
MODEL_VERSION = "faster-whisper-small-int8@536b066"
RECORDED_MODEL_REVISION = "ebe41f70d5b6dfa9166e2c581c45c9c0cfc57b66"
RECORDED_MODEL_VERSION = "faster-whisper-base-batch-int8@ebe41f7"
RECOVERED_MODEL_VERSION = f"{RECORDED_MODEL_VERSION}+gap-retry"
MIN_RECOVERY_SAMPLES = SAMPLE_RATE
MAX_RECOVERY_SAMPLES = 30 * SAMPLE_RATE


def uncovered_voice(voice: list[dict], spans: list[tuple[float, float, str]]) -> list[tuple[int, int]]:
    """Find full VAD regions that have no decoded text and combine adjacent regions."""
    uncovered: list[tuple[int, int]] = []
    for region in voice:
        start, end = region["start"], region["end"]
        if any(left * SAMPLE_RATE < end and right * SAMPLE_RATE > start for left, right, _ in spans):
            continue
        if uncovered and start <= uncovered[-1][1] and end - uncovered[-1][0] <= MAX_RECOVERY_SAMPLES:
            uncovered[-1] = (uncovered[-1][0], end)
        else:
            uncovered.append((start, end))
    return [(start, end) for start, end in uncovered if end - start >= MIN_RECOVERY_SAMPLES]


class AudioStream:
    def __init__(self, stream_id: str, transcribe: TranscribeFn, keep_audio: bool = False):
        """keep_audio: 녹화가 끝난 뒤 답변 전체 음성이 필요할 때(외부 전사 보정, app/stt/gemini_fix.py). 5분 최대 약 19MB."""
        self.stream_id = stream_id
        self._transcriber = ChunkedTranscriber(transcribe, rate=SAMPLE_RATE)
        self._pending: dict | None = None
        self._last_sequence = -1
        self.position = 0  # 지금까지 받은(빈틈 채움 포함) 표본 수 = 다음 표본의 녹화 기준 위치
        self.truncated = False  # 5분을 넘어 버린 음성이 있다
        self.segments: list[Segment] = []
        self._kept: list[np.ndarray] | None = [] if keep_audio else None

    def accept_header(self, h: dict) -> None:
        if h.get("stream_id") != self.stream_id:
            raise FrameError("STREAM_MISMATCH", "입장권의 stream_id 와 다르다")
        for k in ("sequence", "capture_ms", "byte_count"):
            if not isinstance(h.get(k), int) or isinstance(h.get(k), bool) or h[k] < 0:
                raise FrameError("BAD_HEADER", f"{k} 는 0 이상 정수")
        if h.get("sample_rate") != SAMPLE_RATE or h.get("channels") != 1:
            raise FrameError("BAD_HEADER", "음성은 16000Hz mono")
        if h["byte_count"] > MAX_AUDIO_BYTES:
            raise FrameError("FRAME_TOO_LARGE", "음성 조각은 128KiB 이하")
        if h["byte_count"] < 2 or h["byte_count"] % 2:
            raise FrameError("BAD_HEADER", "byte_count 는 2 이상 짝수(16비트 표본)")
        if h["sequence"] <= self._last_sequence:
            raise FrameError("OUT_OF_ORDER", "음성 sequence 가 줄었거나 같다")
        self._pending = h

    def accept_pcm(self, data: bytes) -> np.ndarray:
        """헤더와 맞는지 보고, 녹화 기준 시각에 맞춘 float32 표본을 돌려준다(빈 배열일 수 있다)."""
        h = self._pending
        if h is None:
            raise FrameError("NO_HEADER", "헤더 없이 음성이 왔다")
        self._pending = None
        if len(data) != h["byte_count"]:
            raise FrameError("SIZE_MISMATCH", "byte_count 와 실제 크기가 다르다")
        self._last_sequence = h["sequence"]
        samples = np.frombuffer(data, dtype="<i2").astype(np.float32) / 32768.0
        start = h["capture_ms"] * SAMPLE_RATE // 1000
        if start > self.position:
            # 빠진 조각(네트워크·탭 전환)은 무음으로 채워 뒤 문장의 시각이 밀리지 않게 한다
            samples = np.concatenate([np.zeros(start - self.position, dtype=np.float32), samples])
        elif start < self.position:
            samples = samples[self.position - start:]  # 이미 받은 시간과 겹친 부분
        room = MAX_SAMPLES - self.position
        if len(samples) > room:
            samples = samples[:max(room, 0)]
            self.truncated = True
        self.position += len(samples)
        if self._kept is not None and len(samples):
            self._kept.append(samples)
        return samples

    def audio(self) -> np.ndarray:
        """받은 음성 전체(녹화 기준 시각, 빈틈은 무음). keep_audio 가 아니면 빈 배열."""
        if not self._kept:
            return np.zeros(0, dtype=np.float32)
        return np.concatenate(self._kept)

    def feed(self, samples: np.ndarray) -> None:
        if len(samples):
            self.segments += self._transcriber.feed(samples)

    def finish(self) -> list[Segment]:
        self.segments += self._transcriber.finish()
        return self.segments

    @property
    def received_ms(self) -> int:
        return self.position * 1000 // SAMPLE_RATE


def transcript_payload(segments: list[Segment], stream_id: str, input_revision: int,
                       model_version: str = MODEL_VERSION, received_ms: int = MAX_AUDIO_MS) -> dict:
    """전사 구간 → SttTranscriptRequest(internal.yaml). DB 제약(0 ≤ start < end ≤ 300000, 빈 문장 없음)에 맞춘다.
    Whisper 는 마지막 문장 끝을 받은 음성보다 조금 뒤로 찍기도 해서 received_ms 로 자른다."""
    limit = min(received_ms, MAX_AUDIO_MS)
    spans = []
    for s in sorted(segments, key=lambda s: (s.start_ms, s.end_ms)):
        text = s.text.strip()
        start = max(0, s.start_ms)
        end = min(max(s.end_ms, start + 1), limit)
        if not text or start >= end:
            continue
        spans.append({"sequence": len(spans), "start_ms": start, "end_ms": end, "text": text})
    return {"schema_version": "1", "input_revision": input_revision, "stream_id": stream_id,
            "model_version": model_version, "spans": spans}


class WhisperEngine:
    """faster-whisper 한 벌을 모든 스트림이 나눠 쓴다. num_workers 만큼 동시에 전사할 수 있다."""

    def __init__(self, model_dir: Path | None, cpu_threads: int = 4, num_workers: int = 2):
        from faster_whisper import WhisperModel
        self._model_dir = model_dir
        self._cpu_threads = cpu_threads
        # model_dir 이 있으면(Docker) 빌드 때 받은 파일만 쓴다. 없으면 기본 캐시에서 찾고 없으면 받는다
        self.model = WhisperModel(MODEL_SIZE, device="cpu", compute_type="int8", cpu_threads=cpu_threads,
                                  num_workers=num_workers, revision=MODEL_REVISION,
                                  download_root=str(model_dir) if model_dir else None,
                                  local_files_only=model_dir is not None)

    def __call__(self, audio: np.ndarray) -> list[tuple[float, float, str]]:
        segments, _ = self.model.transcribe(audio, language="ko", beam_size=1, vad_filter=True,
                                            condition_on_previous_text=False)
        return [(s.start, s.end, s.text) for s in segments]  # 제너레이터라 여기서 실제로 전사한다

    def _recorded_pipeline(self, size: str, revision: str, threads: int):
        from faster_whisper import BatchedInferencePipeline, WhisperModel

        model = WhisperModel(size, device="cpu", compute_type="int8", cpu_threads=threads,
                             num_workers=1, revision=revision,
                             download_root=str(self._model_dir) if self._model_dir else None,
                             local_files_only=self._model_dir is not None)
        return BatchedInferencePipeline(model)

    @cached_property
    def recorded_model(self):
        return self._recorded_pipeline("base", RECORDED_MODEL_REVISION, min(2, self._cpu_threads))

    def transcribe_recording(self, audio: np.ndarray) -> tuple[list[tuple[float, float, str]], str]:
        from faster_whisper.vad import VadOptions, get_speech_timestamps

        vad = VadOptions(max_speech_duration_s=30, min_silence_duration_ms=160)
        voice = get_speech_timestamps(audio, vad)
        if not voice:
            return [], RECORDED_MODEL_VERSION
        segments, _ = self.recorded_model.transcribe(
            audio, language="ko", beam_size=1, vad_filter=True, without_timestamps=False, batch_size=8,
            vad_parameters={"min_silence_duration_ms": vad.min_silence_duration_ms},
        )
        spans = [(s.start, s.end, s.text) for s in segments if s.text.strip()]
        gaps = uncovered_voice(voice, spans)
        if not gaps:
            return spans, RECORDED_MODEL_VERSION

        normalized = audio.copy()
        clips = []
        for start, end in gaps:
            clip = normalized[start:end]
            # Normalize quiet speech in isolation without amplifying the rest of the recording.
            peak = float(np.max(np.abs(clip)))
            if peak < 0.1:
                clip *= min(8.0, 0.1 / max(peak, 1e-6))
            clips.append({"start": start / SAMPLE_RATE, "end": end / SAMPLE_RATE})
        retry, _ = self.recorded_model.transcribe(normalized, language="ko", beam_size=1,
                                                 clip_timestamps=clips, without_timestamps=False, batch_size=8)
        recovered = []
        for s in retry:
            for clip in clips:
                right = min(s.end, clip["end"])
                if clip["start"] <= s.start < right and s.text.strip():
                    recovered.append((s.start, right, s.text))
                    break
        return sorted(spans + recovered), RECOVERED_MODEL_VERSION if recovered else RECORDED_MODEL_VERSION
