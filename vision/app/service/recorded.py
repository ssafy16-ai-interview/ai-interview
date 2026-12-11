"""Analyze a stored MP4 with the same STT and observation contracts as live capture."""
import json
from collections.abc import Callable
from contextlib import contextmanager
from pathlib import Path
from typing import BinaryIO
import urllib.request

import cv2
import numpy as np

from app.service.audio import MAX_AUDIO_MS, MODEL_VERSION, SAMPLE_RATE, transcript_payload
from app.service.progressive import NoRedirect
from app.service.session import Analyze, StreamSession
from app.stt.chunker import Segment, TranscribeFn

MAX_FILE_BYTES = 200 * 1024 * 1024
FRAME_MS = 200
MAX_FRAME_SIDE = 480
Recording = Path | Callable[[], BinaryIO]


class InvalidRecording(ValueError):
    pass


def save_original(base_url: str, token: str, claims: dict, destination: Path) -> None:
    url = (f"{base_url.rstrip('/')}/internal/v1/rounds/{claims['round_id']}"
           f"/originals/{claims['media_id']}?revision={claims['input_revision']}")
    request = urllib.request.Request(url, headers={"Authorization": f"Bearer {token}"})
    # Only the configured API is allowed to receive the service credential.
    with urllib.request.build_opener(NoRedirect).open(request, timeout=15) as source, destination.open("wb") as target:
        expected = int(source.headers.get("Content-Length", "0"))
        if not 0 < expected <= MAX_FILE_BYTES:
            raise InvalidRecording("Invalid original size")
        size = 0
        while data := source.read(1024 * 1024):
            size += len(data)
            if size > expected:
                raise InvalidRecording("Invalid original size")
            target.write(data)
        if size != expected:
            raise InvalidRecording("Incomplete original")


@contextmanager
def open_mp4(recording: Recording):
    import av

    options = {"enable_drefs": "0", "protocol_whitelist": "file"}
    if isinstance(recording, Path):
        with av.open(str(recording), format="mov", options=options) as source:
            yield source
    else:
        with recording() as reader, av.open(reader, format="mov", options=options) as source:
            yield source


def check_original(path: Recording) -> None:
    with open_mp4(path) as source:
        if not source.streams.video or not source.streams.audio:
            raise InvalidRecording("MP4 needs video and audio")
        video = source.streams.video[0]
        if not 0 < video.width * video.height <= 3840 * 2160:
            raise InvalidRecording("Unsupported resolution")
        # Allow room for the container's final AAC padding.
        if source.duration is None or not 0 < source.duration <= MAX_AUDIO_MS * 1000 + 100_000:
            raise InvalidRecording("MP4 exceeds the recording limit")


def transcribe_file(path: Recording, claims: dict, transcribe: TranscribeFn) -> dict:
    import av

    limit = SAMPLE_RATE * MAX_AUDIO_MS // 1000
    samples = np.zeros(limit, dtype=np.float32)
    audio_end = 0
    with open_mp4(path) as source:
        origin = (source.start_time or 0) / av.time_base
        stream = source.streams.audio[0]
        # Account for the audio track's offset on the video timeline.
        resampler = av.AudioResampler(format="flt", layout="mono", rate=SAMPLE_RATE)

        def write(frame) -> None:
            nonlocal audio_end
            start = round((frame.time - origin) * SAMPLE_RATE) if frame.time is not None else audio_end
            values = frame.to_ndarray().reshape(-1)
            left = max(0, start)
            right = min(limit, start + len(values))
            if left < right:
                samples[left:right] = values[left - start:right - start]
                audio_end = max(audio_end, right)

        for frame in source.decode(stream):
            for converted in resampler.resample(frame):
                write(converted)
            if audio_end >= limit:
                break
        else:
            for converted in resampler.resample(None):
                write(converted)

    if not audio_end:
        raise InvalidRecording("No audio samples")
    recorded = getattr(transcribe, "transcribe_recording", None)
    audio = samples[:audio_end]
    segments, model_version = recorded(audio) if recorded else (transcribe(audio), MODEL_VERSION)
    spans = [Segment(round(start * 1000), round(end * 1000), text) for start, end, text in segments]
    if not spans:
        raise InvalidRecording("No speech detected")
    return transcript_payload(spans, claims["stream_id"], claims["input_revision"],
                              model_version=model_version,
                              received_ms=audio_end * 1000 // SAMPLE_RATE)


def sampled_frames(path: Recording):
    import av

    with open_mp4(path) as source:
        origin = (source.start_time or 0) / av.time_base
        stream = source.streams.video[0]
        next_ms = 0
        stream.codec_context.thread_count = 2
        stream.thread_type = "AUTO"
        for frame in source.decode(stream):
            if frame.time is None:
                continue
            capture_ms = round((frame.time - origin) * 1000)
            if capture_ms < next_ms:
                continue
            if capture_ms + FRAME_MS > MAX_AUDIO_MS:
                break
            next_ms = (capture_ms // FRAME_MS + 1) * FRAME_MS
            scale = min(1, MAX_FRAME_SIDE / max(frame.width, frame.height))
            width, height = max(1, round(frame.width * scale)), max(1, round(frame.height * scale))
            image = frame.reformat(width=width, height=height, format="bgr24").to_ndarray()
            rotation = (-getattr(frame, "rotation", 0)) % 360
            rotation = rotation if rotation in (0, 90, 180, 270) else 0
            yield image, rotation, capture_ms


def observe_file(path: Recording, claims: dict, analyze: Analyze) -> list[dict]:
    session = StreamSession(claims["round_id"], claims["stream_id"], claims["input_revision"], analyze,
                            frame_s=FRAME_MS / 1000)
    analyze_recording = getattr(analyze, "analyze_recording_images", None)
    analyze_image = getattr(analyze, "analyze_image", None)
    frames = sampled_frames(path)
    if analyze_recording is not None:
        session.rows.extend(analyze_recording(frames))
    else:
        sequence = 0
        for image, rotation, capture_ms in frames:
            if analyze_image is not None:
                session.rows.append(analyze_image(image, rotation, capture_ms))
                continue
            success, jpeg = cv2.imencode(".jpg", image, [cv2.IMWRITE_JPEG_QUALITY, 75])
            if not success or jpeg.nbytes > 256 * 1024:
                continue
            session.accept_header(json.dumps({"type": "frame", "stream_id": claims["stream_id"], "sequence": sequence,
                                              "capture_ms": capture_ms, "width": image.shape[1], "height": image.shape[0],
                                              "rotation_deg": rotation,
                                              "byte_count": jpeg.nbytes}))
            session.accept_jpeg(jpeg.tobytes())
            sequence += 1
    if not session.rows:
        raise InvalidRecording("No video frames decoded")
    return session.finish()
