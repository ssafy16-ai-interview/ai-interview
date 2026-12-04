"""AI-02 행동 판정 규칙 (docs/spec/evaluation-criteria.md C-1, nonverbal-v0 초안).

MediaPipe 없이 테스트할 수 있게 좌표(정규화 0~1)만 받는다. 숫자는 모두 [임시] 값이다.
"""

from __future__ import annotations

from dataclasses import dataclass

# C1-1 hand_near_face [임시]
FACE_BOX_MARGIN = 0.10      # 얼굴 상자를 얼굴 폭의 10%씩 넓힌다
MIN_POINTS_INSIDE = 3       # 손 관절 21개 중 3개 이상
OCCLUSION_HAND_RATIO = 1.5  # 손 상자 폭 ≥ 얼굴 폭 × 1.5 → 카메라 앞 가림
GAP_MERGE_S = 0.4
MIN_DURATION_S = 1.0

# Face Mesh 랜드마크 번호
NOSE_BRIDGE, NOSE_TIP, LOWER_LIP, MOUTH_LEFT, MOUTH_RIGHT = 168, 1, 17, 61, 291


def _box(points):
    xs = [p[0] for p in points]
    ys = [p[1] for p in points]
    return min(xs), min(ys), max(xs), max(ys)


def hand_face_state(face: list[tuple[float, float]] | None,
                    hands: list[list[tuple[float, float]]]) -> dict:
    """프레임 하나의 상태: near(bool), occlusion(bool), points(int), region(str|None).

    face: 얼굴 랜드마크 (x, y) 목록 (478개), 없으면 None. hands: 손마다 관절 21개 (x, y).
    좌표는 이미지 기준 정규화 값이라 가로세로 비율이 다르다. 폭 비교는 같은 축(x)끼리만 한다.
    """
    state = {"near": False, "occlusion": False, "points": 0, "region": None}
    if not face or not hands:
        return state
    fx0, fy0, fx1, fy1 = _box(face)
    fw, fh = fx1 - fx0, fy1 - fy0
    mx, my = fw * FACE_BOX_MARGIN, fh * FACE_BOX_MARGIN
    bx0, by0, bx1, by1 = fx0 - mx, fy0 - my, fx1 + mx, fy1 + my

    best_points, best_inside = 0, []
    for hand in hands:
        hx0, _, hx1, _ = _box(hand)
        if fw > 0 and (hx1 - hx0) >= fw * OCCLUSION_HAND_RATIO:
            state["occlusion"] = True
            continue
        inside = [p for p in hand if bx0 <= p[0] <= bx1 and by0 <= p[1] <= by1]
        if len(inside) > best_points:
            best_points, best_inside = len(inside), inside
    state["points"] = best_points
    if best_points >= MIN_POINTS_INSIDE:
        state["near"] = True
        state["region"] = classify_region(face, best_inside)
    return state


def classify_region(face, inside) -> str:
    """얼굴 상자 안 손 관절이 가장 많이 몰린 곳: eyes_forehead / mouth / chin_cheek."""
    bridge_y = face[NOSE_BRIDGE][1]
    tip_y, lip_y = face[NOSE_TIP][1], face[LOWER_LIP][1]
    mouth_x0, mouth_x1 = sorted((face[MOUTH_LEFT][0], face[MOUTH_RIGHT][0]))
    counts = {"eyes_forehead": 0, "mouth": 0, "chin_cheek": 0}
    for x, y in inside:
        if y < bridge_y:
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
