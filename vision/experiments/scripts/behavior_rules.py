"""AI-02 행동 판정 규칙 (docs/spec/evaluation-criteria.md C-1).

MediaPipe 없이 테스트할 수 있게 좌표(정규화 0~1)만 받는다. 숫자는 모두 [임시] 값이다.
v1 (12-04): 카메라 가림은 손바닥 길이로, 부위는 손가락 끝으로 판단한다(docs/research/ai-02-behavior.md 2차).
"""

from __future__ import annotations

import math
from dataclasses import dataclass

RUBRIC_VERSION = "nonverbal-v1"

# C1-1 hand_near_face [임시]
FACE_BOX_MARGIN = 0.10      # 얼굴 상자를 얼굴 폭의 10%씩 넓힌다
MIN_POINTS_INSIDE = 3       # 손 관절 21개 중 3개 이상
# 손바닥 길이(손목~가운데 손가락 뿌리) ≥ 얼굴 높이 × 0.70 → 손이 카메라 쪽에 있어 크게 보인다(가림).
# p01·p02 실측: 얼굴에 댄 손 0.19~0.60, 카메라 가림 0.69~1.09. 간격이 좁아 새 영상으로 다시 확인한다.
OCCLUSION_PALM_RATIO = 0.70
GAP_MERGE_S = 0.4
MIN_DURATION_S = 1.0

# Face Mesh 랜드마크 번호
FOREHEAD_TOP, CHIN = 10, 152
NOSE_BRIDGE, NOSE_TIP, LOWER_LIP, MOUTH_LEFT, MOUTH_RIGHT = 168, 1, 17, 61, 291
# Hand 랜드마크 번호
WRIST, MIDDLE_MCP = 0, 9
FINGERTIPS = (4, 8, 12, 16, 20)


def _box(points):
    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    return min(xs), min(ys), max(xs), max(ys)


def palm_ratio(face, hand, aspect: float = 1.0) -> float:
    """손바닥 길이 / 얼굴 높이. aspect = 이미지 폭/높이 (정규화 좌표를 픽셀 비율로 되돌린다)."""
    face_h = abs(face[CHIN][1] - face[FOREHEAD_TOP][1])
    if face_h <= 0:
        return 0.0
    dx = (hand[MIDDLE_MCP][0] - hand[WRIST][0]) * aspect
    dy = hand[MIDDLE_MCP][1] - hand[WRIST][1]
    return math.hypot(dx, dy) / face_h


def hand_face_state(face: list[tuple[float, float]] | None,
                    hands: list[list[tuple[float, float]]], aspect: float = 1.0) -> dict:
    """프레임 하나의 상태: near(bool), occlusion(bool), points(int), region(str|None).

    face: 얼굴 랜드마크 (x, y) 목록 (478개), 없으면 None. hands: 손마다 관절 21개 (x, y).
    aspect: 이미지 폭/높이. 정규화 좌표는 가로세로 단위가 달라서 길이를 잴 때 쓴다.
    """
    state = {"near": False, "occlusion": False, "points": 0, "region": None}
    if not face or not hands:
        return state
    fx0, fy0, fx1, fy1 = _box(face)
    fw, fh = fx1 - fx0, fy1 - fy0
    mx, my = fw * FACE_BOX_MARGIN, fh * FACE_BOX_MARGIN
    bx0, by0, bx1, by1 = fx0 - mx, fy0 - my, fx1 + mx, fy1 + my

    best_inside: list[tuple[int, tuple[float, float]]] = []
    for hand in hands:
        inside = [(i, p) for i, p in enumerate(hand) if bx0 <= p[0] <= bx1 and by0 <= p[1] <= by1]
        if not inside:
            continue
        if palm_ratio(face, hand, aspect) >= OCCLUSION_PALM_RATIO:
            state["occlusion"] = True
            continue
        if len(inside) > len(best_inside):
            best_inside = inside
    state["points"] = len(best_inside)
    if len(best_inside) >= MIN_POINTS_INSIDE:
        state["near"] = True
        tips = [p for i, p in best_inside if i in FINGERTIPS]
        state["region"] = classify_region(face, tips or [p for _, p in best_inside])
    return state


def classify_region(face, points) -> str:
    """점들이 가장 많이 몰린 얼굴 부위: eyes_forehead / mouth / chin_cheek.

    손가락 끝을 넘기는 것이 기본이다. 손바닥·손목까지 세면 눈을 비벼도 아래쪽으로 기운다(v0 오류).
    눈 영역은 콧등과 코끝의 중간까지로 본다(눈 바로 아래를 비비는 손가락 포함).
    """
    bridge_y = face[NOSE_BRIDGE][1]
    tip_y, lip_y = face[NOSE_TIP][1], face[LOWER_LIP][1]
    eyes_y = (bridge_y + tip_y) / 2
    mouth_x0, mouth_x1 = sorted((face[MOUTH_LEFT][0], face[MOUTH_RIGHT][0]))
    counts = {"eyes_forehead": 0, "mouth": 0, "chin_cheek": 0}
    for x, y in points:
        if y < eyes_y:
            counts["eyes_forehead"] += 1
        elif tip_y <= y <= lip_y and mouth_x0 <= x <= mouth_x1:
            counts["mouth"] += 1
        else:
            counts["chin_cheek"] += 1
    return max(counts, key=lambda k: counts[k])


@dataclass
class Segment:
    start_s: float
    end_s: float

    @property
    def duration_s(self) -> float:
        return self.end_s - self.start_s


def to_segments(times_s: list[float], flags: list[bool], frame_s: float,
                gap_s: float = GAP_MERGE_S, min_s: float = MIN_DURATION_S) -> list[Segment]:
    """참인 프레임을 구간으로 묶는다. gap_s 이하로 끊긴 틈은 잇고, min_s 미만 구간은 버린다.

    구간 끝은 마지막 참 프레임 시각 + frame_s(그 프레임이 화면에 있던 시간)다.
    """
    if len(times_s) != len(flags):
        raise ValueError("times_s 와 flags 길이가 다르다")
    raw: list[Segment] = []
    for t, f in zip(times_s, flags):
        if not f:
            continue
        if raw and t - raw[-1].end_s <= gap_s + 1e-9:
            raw[-1].end_s = t + frame_s
        else:
            raw.append(Segment(t, t + frame_s))
    return [s for s in raw if s.duration_s + 1e-9 >= min_s]
