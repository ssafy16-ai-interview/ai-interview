"""Analyze a stored MP4 with the same STT and observation contracts as live capture."""
import json
import queue
import threading
from collections.abc import Callable, Iterable, Iterator
from contextlib import contextmanager
from pathlib import Path
from typing import BinaryIO
import urllib.request

import cv2
import numpy as np

from app.service.audio import MAX_AUDIO_MS, MODEL_VERSION, SAMPLE_RATE, transcript_payload
from app.service.progressive import MAX_FILE_BYTES, NoRedirect
from app.service.session import Analyze, StreamSession
from app.stt.chunker import Segment, TranscribeFn
from app.stt.gemini_fix import GeminiFix

FRAME_MS = 200
MAX_FRAME_SIDE = 480
PREFETCH_FRAMES = 16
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


def transcribe_file(path: Recording, claims: dict, transcribe: TranscribeFn,
                    video_may_run: threading.Event | None = None, fix: GeminiFix | None = None) -> dict:
    """Collect the audio track, then transcribe it.

    Collecting mostly waits for the upload. Only the model step needs the CPU, so
    `video_may_run` is cleared for that step and video observation pauses meanwhile.
    A recording without speech yields empty `spans`, as live capture does, so the
    nonverbal observations are still delivered.
    `fix` (consent and flag already checked by the caller) corrects span text with an
    external model after the local step; it waits on the network, so video keeps running.
    """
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
    if video_may_run is not None:
        video_may_run.clear()
    try:
        segments, model_version = recorded(audio) if recorded else (transcribe(audio), MODEL_VERSION)
    finally:
        if video_may_run is not None:
            video_may_run.set()
    spans = [Segment(round(start * 1000), round(end * 1000), text) for start, end, text in segments]
    if fix is not None:
        fixed = fix.apply(audio, [s for s in spans if s.text.strip()], model_version, stream=claims["stream_id"])
        spans, model_version = fixed.segments, fixed.model_version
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


def prefetched(items: Iterable, size: int = PREFETCH_FRAMES) -> Iterator:
    """Run the producer (MP4 decode and resize) on its own thread.

    Face tracking must see frames in order on one graph, so the analysis thread
    stays single; only decoding moves off it. PyAV and MediaPipe release the GIL
    in native code, so the two overlap on separate cores.
    """
    done = object()
    buffer: queue.Queue = queue.Queue(size)
    stop = threading.Event()

    def put(item) -> bool:
        while not stop.is_set():
            try:
                buffer.put(item, timeout=0.1)
                return True
            except queue.Full:
                continue
        return False

    def produce() -> None:
        try:
            for item in items:
                if not put((None, item)):
                    return
            put((None, done))
        except BaseException as error:  # handed to the consumer, which raises it
            put((error, None))

    thread = threading.Thread(target=produce, name="mp4-decode", daemon=True)
    thread.start()
    try:
        while True:
            error, item = buffer.get()
            if error is not None:
                raise error
            if item is done:
                return
            yield item
    finally:
        stop.set()
        thread.join()


def held_while_paused(items: Iterable, may_run: threading.Event) -> Iterator:
    """Hand out the next frame only while `may_run` is set.

    The decode thread stops once its buffer is full and queued hand frames drain,
    so the CPU goes to the transcriber within a few frames.
    """
    for item in items:
        may_run.wait()
        yield item


def observe_file(path: Recording, claims: dict, analyze: Analyze,
                 may_run: threading.Event | None = None) -> list[dict]:
    session = StreamSession(claims["round_id"], claims["stream_id"], claims["input_revision"], analyze,
                            frame_s=FRAME_MS / 1000)
    analyze_recording = getattr(analyze, "analyze_recording_images", None)
    analyze_image = getattr(analyze, "analyze_image", None)
    frames = prefetched(sampled_frames(path))
    if may_run is not None:
        frames = held_while_paused(frames, may_run)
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
