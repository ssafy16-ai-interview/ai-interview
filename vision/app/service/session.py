"""스트림 하나(한 답변 녹화): 프레임 헤더·JPEG 검사 → 프레임마다 행동 값 → 끝나면 ObservationBatch 목록.

추론(analyze)은 밖에서 받는다. 그래서 MediaPipe 없이 테스트할 수 있다.
프레임 전송 형식: PREDEV 「프레임 전송」 = JSON 헤더 문자 메시지 + 바로 뒤 JPEG 바이너리 메시지.
"""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from typing import Callable

from app.pipelines.nonverbal import observe

MAX_FRAME_BYTES = 256 * 1024
MAX_SIDE = 640
ROTATIONS = (0, 90, 180, 270)
BATCH_WINDOW_MS = 10_000  # internal.yaml: 배치 시간 범위 10초
BATCH_MAX_EVENTS = 100
# main.py 의 mp4 로그와 같이 uvicorn 로거 아래에 둬야 INFO 가 컨테이너 로그에 남는다
log = logging.getLogger("uvicorn.error").getChild("observe")

# (jpeg 바이트, 회전 각도, capture_ms) → frame_row 한 줄. 디코드 실패는 FrameError("BAD_JPEG")
Analyze = Callable[[bytes, int, int], dict]


class FrameError(ValueError):
    def __init__(self, code: str, message: str):
        super().__init__(message)
        self.code = code


@dataclass(frozen=True)
class Frame:
    """헤더 검사를 마치고 분석을 기다리는 JPEG 한 장."""
    data: bytes
    rotation_deg: int
    capture_ms: int


class StreamSession:
    def __init__(self, round_id: str, stream_id: str, input_revision: int, analyze: Analyze,
                 frame_s: float = 0.1):
        self.round_id = round_id
        self.stream_id = stream_id
        self.input_revision = input_revision
        self.frame_s = frame_s
        self._analyze = analyze
        self._pending: dict | None = None
        self._last_sequence = -1
        self._last_capture_ms = -1
        self.rows: list[dict] = []
        self.dropped = 0  # 순번이 건너뛴 프레임 수(네트워크·브라우저에서 빠짐)
        self.skipped = 0  # 받았지만 분석이 밀려 서버가 버린 프레임 수(main.py _FrameWorker)
        self.unreadable = 0  # 읽지 못한 JPEG 수(전에는 순번 틈으로 dropped 에 셌다). 분석 작업자만 바꾼다

    def accept_header(self, text: str) -> dict:
        try:
            h = json.loads(text)
        except ValueError as e:
            raise FrameError("BAD_HEADER", "JSON 이 아니다") from e
        if not isinstance(h, dict) or h.get("type") != "frame":
            raise FrameError("BAD_HEADER", "type 이 frame 이 아니다")
        if h.get("stream_id") != self.stream_id:
            raise FrameError("STREAM_MISMATCH", "입장권의 stream_id 와 다르다")
        for k in ("sequence", "capture_ms", "width", "height", "rotation_deg", "byte_count"):
            if not isinstance(h.get(k), int) or isinstance(h.get(k), bool) or h[k] < 0:
                raise FrameError("BAD_HEADER", f"{k} 는 0 이상 정수")
        if h["rotation_deg"] not in ROTATIONS:
            raise FrameError("BAD_HEADER", "rotation_deg 는 0·90·180·270")
        if not 0 < h["byte_count"] <= MAX_FRAME_BYTES:
            raise FrameError("FRAME_TOO_LARGE", "JPEG 는 256KiB 이하")
        if max(h["width"], h["height"]) > MAX_SIDE:
            raise FrameError("BAD_HEADER", "긴 변은 640px 이하")
        if h["sequence"] <= self._last_sequence:
            raise FrameError("OUT_OF_ORDER", "sequence 가 줄었거나 같다")
        if h["capture_ms"] < self._last_capture_ms:
            raise FrameError("OUT_OF_ORDER", "capture_ms 가 줄었다")
        self._pending = h
        return h

    def take_jpeg(self, data: bytes) -> Frame:
        """헤더와 짝을 맞추고 순번을 센다(가볍다). 분석은 analyze_frame 이 따로 한다.

        순번·시각은 여기서 넘긴다. 다음 헤더는 앞 프레임 분석이 끝나기 전에 검사하기 때문이다.
        """
        h = self._pending
        if h is None:
            raise FrameError("NO_HEADER", "헤더 없이 JPEG 가 왔다")
        self._pending = None
        if len(data) != h["byte_count"]:
            raise FrameError("SIZE_MISMATCH", "byte_count 와 실제 크기가 다르다")
        self.dropped += h["sequence"] - self._last_sequence - 1 if self._last_sequence >= 0 else 0
        self._last_sequence = h["sequence"]
        self._last_capture_ms = h["capture_ms"]
        return Frame(data, h["rotation_deg"], h["capture_ms"])

    def analyze_frame(self, frame: Frame) -> dict:
        try:
            row = self._analyze(frame.data, frame.rotation_deg, frame.capture_ms)
        except FrameError:
            self.unreadable += 1
            raise
        self.rows.append(row)
        return row

    def accept_jpeg(self, data: bytes) -> dict:
        return self.analyze_frame(self.take_jpeg(data))

    def finish(self) -> list[dict]:
        """녹화가 끝나면 한 번 부른다. 판정은 모은 행 전체로 한다(본인 기준값이 처음 3초에서 나오므로)."""
        result = observe(self.rows, frame_s=self.frame_s)
        log_gaze(self.round_id, len(self.rows), result)
        quality = result["quality"]
        if self.dropped or self.skipped or self.unreadable:
            # 서버가 버린 프레임도 행이 없으니 유효 fps 가 내려가고(LOW_FPS) 1초 넘는 틈은 유효 구간에서 빠진다
            log.info("frames round=%s analyzed=%d dropped=%d skipped=%d unreadable=%d", self.round_id,
                     len(self.rows), self.dropped, self.skipped, self.unreadable)
            for q in quality:
                q["quality_flags"].append("FRAME_DROPPED")
        return to_batches(result["events"], quality, self.stream_id, self.input_revision)


def log_gaze(round_id: str, frames: int, result: dict) -> None:
    """시선 판정 근거를 숫자로만 한 줄 남긴다. 프레임 값은 저장하지 않아 놓친 시선을 다시 볼 수 없었다(11차)."""
    s = result.get("summary") or {}
    dists = s.get("distributions") or {}

    def max_abs(d):
        return None if not d else round(max(abs(d["min"]), abs(d["max"])), 1)

    log.info("gaze round=%s frames=%d max_abs_h=%s max_abs_v=%s longest_off_s=%s far_excluded_frames=%s events=%d",
             round_id, frames, max_abs(dists.get("gaze_h_deg")), max_abs(dists.get("gaze_v_deg")),
             s.get("gaze_off_longest_s"), s.get("gaze_far_excluded_frames"),
             sum(e["type"] == "GAZE_AWAY" for e in result["events"]))


def to_batches(events: list[dict], quality: list[dict], stream_id: str, input_revision: int) -> list[dict]:
    """이벤트를 시작 시각 순으로 10초 창·100개씩 나눈다. 지표별 품질은 스트림 전체 값이라 마지막 배치에 싣는다."""
    groups: list[list[dict]] = []
    for e in sorted(events, key=lambda e: (e["start_ms"], e["type"])):
        g = groups[-1] if groups else None
        if g is None or len(g) >= BATCH_MAX_EVENTS or e["start_ms"] >= g[0]["start_ms"] + BATCH_WINDOW_MS:
            groups.append([e])
        else:
            g.append(e)
    if not groups:
        groups = [[]]  # 행동이 하나도 없어도 품질은 보내야 한다(관측했는데 없음 ≠ 관측 못 함)
    last = len(groups) - 1
    return [{"schema_version": "1", "input_revision": input_revision, "stream_id": stream_id,
             "batch_sequence": i, "events": g, "quality": quality if i == last else []}
            for i, g in enumerate(groups)]
