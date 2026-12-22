"""행동 구간 → ObservationBatch 의 events·quality (contracts/openapi/internal.yaml, PR #4 초안).

- 시각·횟수·측정값은 모두 여기서 코드가 계산한다(AGENTS.md 2절).
- 얼굴을 못 찾은 프레임은 "행동 없음"이 아니라 관측 못 한 구간으로 quality 에 남긴다(POL-20).
"""

from __future__ import annotations

import statistics
from collections import Counter

from app.detectors import rules as br

# vision 행동 이름 → MetricKey. 예외는 head_shake 하나다(metric_definitions 예시 이름).
METRIC_KEYS = {"head_shake": "HEAD_DIRECTION_CHANGE"}
LOW_FPS = 5.0  # 유효 fps 가 이보다 낮으면 LOW_FPS [임시]. 손은 5fps 로 돈다
# 지표별로 본인 기준값이 있어야 판정할 수 있는 값
NEEDS_BASELINE = {"HEAD_TURN": "yaw", "HEAD_DOWN": "pitch", "GAZE_AWAY": "gaze",
                  "HEAD_DIRECTION_CHANGE": "yaw"}


def metric_key(name: str) -> str:
    return METRIC_KEYS.get(name, name.upper())


def to_ms(seconds: float) -> int:
    return max(0, int(round(seconds * 1000)))


def _inside(rows: list[dict], seg: br.Segment) -> list[dict]:
    return [r for r in rows if seg.start_s <= r["t"] < seg.end_s and r.get("face")]


def _max_abs(values) -> float | None:
    vals = [abs(v) for v in values if v is not None]
    return round(max(vals), 1) if vals else None


def measurements(name: str, rows: list[dict], base: dict) -> dict:
    """구간 안 프레임으로 보고서 근거 값을 만든다. 값이 없으면 키를 넣지 않는다."""
    out: dict = {}
    if name == "hand_near_face":
        regions = [r["region"] for r in rows if r.get("region")]
        if regions:
            out["region"] = Counter(regions).most_common(1)[0][0]
        out["max_points"] = max((r.get("points") or 0 for r in rows), default=0)
    elif name in ("head_turn", "head_down"):
        k = "yaw" if name == "head_turn" else "pitch"
        if base.get(k) is not None:
            v = _max_abs(r[k] - base[k] for r in rows if r.get(k) is not None)
            if v is not None:
                out[f"max_{'abs_' if k == 'yaw' else ''}{k}_delta_deg"] = v
            out[f"baseline_{k}_deg"] = round(base[k], 1)
    elif name == "gaze_away":
        offs = [br.gaze_offset_deg(r, base) for r in rows]
        for i, axis in ((0, "h"), (1, "v")):
            v = _max_abs(o[i] for o in offs)
            if v is not None:
                out[f"max_abs_gaze_{axis}_deg"] = v
    elif name == "smile":
        vals = [r["smile"] for r in rows if r.get("smile") is not None]
        if vals:
            out["mean_smile_score"] = round(statistics.mean(vals), 3)
    elif name == "head_shake":
        yaws = [r.get("yaw") for r in rows]
        t = [r["t"] for r in rows]
        out["direction_changes"] = len(br.turning_points(t, yaws, br.SHAKE_DEADBAND_DEG))
        vals = [y for y in yaws if y is not None]
        if vals:
            out["amplitude_deg"] = round(max(vals) - min(vals), 1)
    elif name == "body_sway":
        xs = [r["cx"] / r["fw"] for r in rows if r.get("cx") is not None and r.get("fw")]
        if xs:
            out["amplitude_face_widths"] = round(max(xs) - min(xs), 3)
    return out


def _clip(start: int, end: int, intervals: list[list[int]] | None) -> list[tuple[int, int]]:
    """이벤트를 유효 관측 구간 안쪽 조각으로 자른다. 관측 못 한 시간에는 행동을 두지 않는다(POL-20)."""
    if intervals is None:
        return [(start, end)] if end > start else []
    return [(max(start, s), min(end, e)) for s, e in intervals if min(end, e) > max(start, s)]


def build_events(rows: list[dict], segs: dict[str, list[br.Segment]], base: dict,
                 valid: dict[str, list[list[int]]] | None = None) -> list[dict]:
    """valid: 지표별 유효 관측 구간(ms). 주면 이벤트를 그 안으로 자른다. 끊긴 고개 돌림은 두 조각이 된다."""
    events = []
    for name, ss in segs.items():
        key = metric_key(name)
        for seg in ss:
            for start, end in _clip(to_ms(seg.start_s), to_ms(seg.end_s), None if valid is None else valid.get(key, [])):
                piece = br.Segment(start / 1000, end / 1000)
                events.append({"type": key, "start_ms": start, "end_ms": end,
                               "measurements": measurements(name, _inside(rows, piece), base),
                               "rubric_version": br.RUBRIC_VERSION})
    return sorted(events, key=lambda e: (e["start_ms"], e["type"]))


# 손이 얼굴에 닿는 것 자체가 관측인 지표. 손 가림 프레임도 유효 구간에 넣는다.
# 나머지(시선·머리 자세·표정·몸 흔들림)는 얼굴 랜드마크가 가려지면 값이 흔들리므로 뺀다.
HAND_METRICS = {"HAND_NEAR_FACE", "HAIR_TOUCH", "GLASSES_TOUCH"}


def _valid_intervals(t: list[float], valid: list[bool], frame_s: float) -> list[list[int]]:
    # 한 프레임짜리 틈은 잇는다(관측 구간을 잘게 쪼개지 않게). 프레임이 오지 않은 1초 이하 틈도 잇는다
    # (행동 구간과 같은 기준). 대신 유효 fps 가 실제 도착 fps 로 내려가 LOW_FPS 가 붙는다
    # 얼굴을 못 찾은 행은 관측 못 함이라 잇지 않는다.
    return [[to_ms(s.start_s), to_ms(s.end_s)]
            for s in br.to_segments(t, valid, frame_s, gap_s=frame_s * 1.5, min_s=0.0)]


def _fps(valid: list[bool], intervals: list[list[int]]) -> float:
    valid_s = sum((e - s) / 1000 for s, e in intervals)
    return round(sum(valid) / valid_s, 2) if valid_s else 0.0


def build_quality(rows: list[dict], frame_s: float, base: dict, names: list[str]) -> list[dict]:
    """지표마다 관측 가능 구간·유효 fps·품질 표시. 모든 지표가 얼굴 검출을 전제로 한다."""
    t = [r["t"] for r in rows]
    face = [bool(r.get("face")) for r in rows]
    occluded = [bool(r.get("occlusion")) for r in rows]
    clear = [f and not o for f, o in zip(face, occluded)]
    groups = {True: (face, _valid_intervals(t, face, frame_s)),      # 손 지표
              False: (clear, _valid_intervals(t, clear, frame_s))}   # 얼굴 지표
    out = []
    for name in names:
        key = metric_key(name)
        hand = key in HAND_METRICS
        valid, intervals = groups[hand]
        fps = _fps(valid, intervals)
        flags = []
        if not all(face):
            flags.append("FACE_NOT_DETECTED")
        if any(occluded) and not hand:
            flags.append("HAND_OCCLUSION")
        if fps < LOW_FPS:
            flags.append("LOW_FPS")
        need = NEEDS_BASELINE.get(key)
        if need and base.get(need) is None:
            flags.append("NO_BASELINE")
        out.append({"metric_key": key, "valid_intervals": intervals, "effective_fps": fps,
                    "quality_flags": flags})
    return out
