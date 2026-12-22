"""AI-02 행동 판정 규칙 (docs/spec/evaluation-criteria.md C-1).

MediaPipe 없이 테스트할 수 있게 좌표(정규화 0~1)만 받는다. 숫자는 모두 [임시] 값이다.
v1 (12-04): 카메라 가림은 손바닥 길이로, 부위는 손가락 끝으로 판단한다(docs/research/ai-02-behavior.md 2차).
v2 (12-22): 최소 지속 시간을 줄였다. 손 1.0→0.5초, 고개 돌림 1.5→0.8초, 시선 1.5→1.2초, 고개 숙임 2.0→1.0초
(팀 촬영본 2개·리허설 1개 전후 비교, ai-02-behavior.md 10차). 기준이 달라 v1 결과와 비교하지 않는다.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

RUBRIC_VERSION = "nonverbal-v2"

# C1-1 hand_near_face [임시]
FACE_BOX_MARGIN = 0.10      # 얼굴 상자를 얼굴 폭의 10%씩 넓힌다
MIN_POINTS_INSIDE = 3       # 손 관절 21개 중 3개 이상
# 손바닥 길이(손목~가운데 손가락 뿌리) ≥ 얼굴 높이 × 0.70 → 손이 카메라 쪽에 있어 크게 보인다(가림).
# p01·p02 실측: 얼굴에 댄 손 0.19~0.60, 카메라 가림 0.69~1.09. 간격이 좁아 새 영상으로 다시 확인한다.
OCCLUSION_PALM_RATIO = 0.70
GAP_MERGE_S = 0.4
MIN_DURATION_S = 0.5
# 프레임이 아예 오지 않은 틈(행 없음)은 이 길이 [임시] 까지 앞뒤 관측으로 잇는다. 브라우저는 vision 이 밀리면
# 프레임을 건너뛰어 12-21 리허설에서는 16초 뒤부터 0.3~0.6초 간격(약 2fps)으로만 왔다(ai-02-behavior.md 9차).
DROPPED_GAP_S = 1.0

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
                gap_s: float = GAP_MERGE_S, min_s: float = MIN_DURATION_S,
                dropped_gap_s: float = DROPPED_GAP_S) -> list[Segment]:
    """참인 프레임을 구간으로 묶는다. gap_s 이하로 끊긴 틈은 잇고, min_s 미만 구간은 버린다.

    두 참 프레임 사이에 행이 하나도 없으면(프레임이 오지 않음) dropped_gap_s 까지 잇는다.
    사이에 거짓 프레임이 있으면 관측했는데 아니었던 것이라 gap_s 만 쓴다.
    구간 끝은 마지막 참 프레임 시각 + frame_s(그 프레임이 화면에 있던 시간)다.
    """
    if len(times_s) != len(flags):
        raise ValueError("times_s 와 flags 길이가 다르다")
    raw: list[Segment] = []
    seen_false = False
    for t, f in zip(times_s, flags):
        if not f:
            seen_false = True
            continue
        hole = t - raw[-1].end_s if raw else None
        if hole is not None and hole <= (gap_s if seen_false else max(gap_s, dropped_gap_s)) + 1e-9:
            raw[-1].end_s = t + frame_s
        else:
            raw.append(Segment(t, t + frame_s))
        seen_false = False
    return [s for s in raw if s.duration_s + 1e-9 >= min_s]


# ---------------------------------------------------------------------------
# C-3 행동 (12-04 추가). 숫자는 모두 [임시] 이고 p01·p02 분포를 본 뒤 정한 시작값이다.

HEAD_TURN_DEG = 25.0        # C1-2 |yaw − 기준| ≥ 25°
HEAD_TURN_MIN_S = 0.8
HEAD_DOWN_DEG = 20.0        # C1-3 pitch − 기준 ≥ 20° (아래)
HEAD_DOWN_MIN_S = 1.0
# 시선은 덜 줄였다: 0.8초에서는 말하며 잠깐 내려다보기·손짓·고개 돌림 끝이 새로 잡힌 것의 대부분이었다(10차)
GAZE_OFF_MIN_S = 1.2
HAIR_TOUCH_MIN_S = 0.5
SMILE_MIN_S = 0.5
# 시선 각도 = 머리 각도 + 눈 위치를 MPIIFaceGaze(노트북 웹캠 15명) 정답 각도에 맞춘 계수 (ai-02-behavior.md 4차).
# 본인 기준값과의 차이에 곱한다. 평가용 5명 캘리브레이션 후 평균 오차: 가로 2.9°, 세로 4.3°
GAZE_H_COEF = {"yaw": 0.94, "gaze": 152.6, "look_lr": 9.8}
GAZE_V_COEF = {"pitch": 0.69, "gaze_v": -5.1, "look_vert": 27.3}
GAZE_OFF_H_DEG = 15.0       # 기준 대비 가로 15° [임시] 이상 (오차 2.9° 의 약 5배)
GAZE_OFF_V_DEG = 15.0       # 기준 대비 세로 15° [임시] 이상. 세로는 오차가 커서 크게 벗어날 때만 본다
# DISFA(전문가 FACS 라벨) 학습용 3명으로 맞춘 값. 처음 보는 3명에서 F1 0.86 (0.30 일 때 0.53)
SMILE_SCORE = 0.73          # mouthSmileLeft/Right 평균
# 찌푸림은 절대값이 사람마다 크게 달라(DISFA F1 0.37) 영상 앞 기준값 대비로 본다(F1 0.53). 피드백에는 쓰지 않는 참고값
BROW_DOWN_DELTA = 0.03
HAIR_SIDE_MARGIN = 0.20     # 머리 영역: 얼굴 폭의 20%씩 좌우로 넓힘
HAIR_HEIGHT = 0.60          # 머리 영역: 얼굴 위쪽 끝에서 얼굴 높이의 60%까지 위
GLASSES_RADIUS = 0.15       # 콧등·눈꼬리에서 얼굴 폭의 15% 안
GLASSES_MAX_S = 2.0         # 안경 고쳐 쓰기는 짧은 동작
GLASSES_MIN_S = 0.2
# 안경을 만지는 손가락도 얼굴 상자 안이라 near 가 함께 켜진다. 이 길이 [임시] 이상 손을 대고 있으면 얼굴 쪽 손으로,
# 그보다 짧으면 안경 만지기로 센다(v1 의 손 최소 시간 1.0초 그대로. 줄이면 안경 만지기가 손으로 바뀐다, 10차)
GLASSES_NEAR_S = 1.0
OCCLUSION_GUARD_S = 1.0      # 카메라 가림 전후 1초 [임시] 안의 짧은 손 동작은 버린다
# C1-4 head_shake: 3초 창에서 yaw 방향 전환 4회 이상, 폭 15° 초과. 전환은 직전 꼭짓점에서 5° [임시] 이상 되돌아올 때만
SHAKE_WINDOW_S, SHAKE_CHANGES, SHAKE_RANGE_DEG, SHAKE_DEADBAND_DEG = 3.0, 4, 15.0, 5.0
# C1-5 body_sway: 5초 창에서 얼굴 중심 x 방향 전환 3회 이상, 폭 ≥ 얼굴 폭 0.3배. 값은 얼굴 폭 단위
SWAY_WINDOW_S, SWAY_CHANGES, SWAY_RANGE, SWAY_DEADBAND = 5.0, 3, 0.3, 0.1

# Face Mesh: 눈꼬리(바깥·안쪽)와 눈동자 중심 (사람 기준 오른쪽 눈 = 화면 왼쪽)
R_EYE_OUT, R_EYE_IN, R_IRIS = 33, 133, 468
L_EYE_IN, L_EYE_OUT, L_IRIS = 362, 263, 473


def euler_deg(m) -> tuple[float, float, float]:
    """4x4(또는 3x3) 회전 행렬 → (pitch, yaw, roll) 도. ZYX 순서.

    MediaPipe 얼굴 변환 행렬 기준 고개를 숙이면 pitch 가 + 다(p02 영상 실측, ai-02-behavior.md 3차).
    판정은 본인 기준값과의 차이로 하고, 고개 돌림(|yaw 차이|)은 좌우 부호와 무관하다.
    """
    r = [[m[i][j] for j in range(3)] for i in range(3)]
    yaw = math.degrees(math.atan2(-r[2][0], math.hypot(r[0][0], r[1][0])))
    pitch = math.degrees(math.atan2(r[2][1], r[2][2]))
    roll = math.degrees(math.atan2(r[1][0], r[0][0]))
    return pitch, yaw, roll


def gaze_ratio(face) -> float | None:
    """두 눈의 눈동자 가로 위치 평균. 0=바깥 눈꼬리, 1=안쪽 눈꼬리 쪽. 정면이면 약 0.5.

    두 눈 모두 '바깥→안쪽' 방향으로 재서, 같은 쪽을 볼 때 한 눈은 커지고 한 눈은 작아진다.
    그래서 화면 기준 좌우 하나의 값으로 만들려면 오른쪽 눈 값과 (1 − 왼쪽 눈 값)을 평균한다.
    """
    if face is None or len(face) <= L_IRIS:
        return None
    def ratio(out_i, in_i, iris_i):
        x0, x1 = face[out_i][0], face[in_i][0]
        if abs(x1 - x0) < 1e-6:
            return None
        return (face[iris_i][0] - x0) / (x1 - x0)
    r, l = ratio(R_EYE_OUT, R_EYE_IN, R_IRIS), ratio(L_EYE_OUT, L_EYE_IN, L_IRIS)
    if r is None or l is None:
        return None
    return (r + (1 - l)) / 2


R_LID_UP, R_LID_DOWN, L_LID_UP, L_LID_DOWN = 159, 145, 386, 374
EYE_OPEN_MIN = 0.15  # 눈꺼풀 간격 / 눈 폭


def gaze_vertical_ratio(face) -> float | None:
    """두 눈의 눈동자 세로 위치 평균. 0=윗눈꺼풀, 1=아랫눈꺼풀. 아래를 볼수록 커진다."""
    if face is None or len(face) <= L_IRIS:
        return None
    vals = []
    for up, down, iris, a, b in ((R_LID_UP, R_LID_DOWN, R_IRIS, R_EYE_OUT, R_EYE_IN),
                                 (L_LID_UP, L_LID_DOWN, L_IRIS, L_EYE_IN, L_EYE_OUT)):
        y0, y1 = face[up][1], face[down][1]
        width = abs(face[b][0] - face[a][0])
        # 깜빡임: 눈꺼풀 간격이 눈 폭의 15% 미만이면 나눗셈이 폭주한다(p01 실측 −718°) → 판정 불가
        if width < 1e-6 or (y1 - y0) < EYE_OPEN_MIN * width:
            return None
        vals.append((face[iris][1] - y0) / (y1 - y0))
    return sum(vals) / 2


def gaze_offset_deg(row: dict, base: dict) -> tuple[float | None, float | None]:
    """본인 기준값 대비 시선이 벗어난 (가로°, 세로°). 세로 + = 아래. 값이 하나라도 없으면 그 축은 None.

    row·base 에 yaw, gaze, look_lr (가로)와 pitch, gaze_v, look_vert (세로)가 있어야 한다.
    """
    def combine(coef):
        if any(row.get(k) is None or base.get(k) is None for k in coef):
            return None
        return sum(c * (row[k] - base[k]) for k, c in coef.items())
    return combine(GAZE_H_COEF), combine(GAZE_V_COEF)


def blend_scores(blendshapes: dict[str, float]) -> dict[str, float]:
    """표정 수치에서 미소·미간 찌푸림·입꼬리 내림 점수(0~1)를 뽑는다."""
    def avg(a, b):
        return (blendshapes.get(a, 0.0) + blendshapes.get(b, 0.0)) / 2
    return {
        "smile": avg("mouthSmileLeft", "mouthSmileRight"),
        "brow_down": avg("browDownLeft", "browDownRight"),
        "frown": avg("mouthFrownLeft", "mouthFrownRight"),
        # 홍채 가로 비율(gaze_ratio)은 위아래 시선을 못 본다. 세로는 표정 수치로 본다(ai-02-behavior.md 3차)
        "look_down": avg("eyeLookDownLeft", "eyeLookDownRight"),
        "look_up": avg("eyeLookUpLeft", "eyeLookUpRight"),
        # 화면 기준 오른쪽을 볼수록 + (왼눈은 바깥쪽, 오른눈은 안쪽으로 감)
        "look_lr": (blendshapes.get("eyeLookOutLeft", 0.0) + blendshapes.get("eyeLookInRight", 0.0)
                    - blendshapes.get("eyeLookInLeft", 0.0) - blendshapes.get("eyeLookOutRight", 0.0)) / 2,
    }


def hair_touch(face, hands, aspect: float = 1.0) -> bool:
    """손가락 끝 2개 이상이 머리 영역(얼굴 위쪽)에 있다. 카메라 가림은 제외."""
    if not face or not hands:
        return False
    fx0, fy0, fx1, fy1 = _box(face)
    fw, fh = fx1 - fx0, fy1 - fy0
    x0, x1 = fx0 - fw * HAIR_SIDE_MARGIN, fx1 + fw * HAIR_SIDE_MARGIN
    y0, y1 = fy0 - fh * HAIR_HEIGHT, fy0 + fh * FACE_BOX_MARGIN
    for hand in hands:
        if palm_ratio(face, hand, aspect) >= OCCLUSION_PALM_RATIO:
            continue
        tips = [hand[i] for i in FINGERTIPS if x0 <= hand[i][0] <= x1 and y0 <= hand[i][1] <= y1]
        if len(tips) >= 2:
            return True
    return False


def glasses_touch(face, hands, aspect: float = 1.0) -> bool:
    """손가락 끝이 콧등이나 눈꼬리 바로 옆에 있다(안경 고쳐 쓰기 후보). 카메라 가림은 제외."""
    if not face or not hands:
        return False
    fx0, _, fx1, _ = _box(face)
    radius = (fx1 - fx0) * GLASSES_RADIUS * aspect
    anchors = [face[NOSE_BRIDGE], face[R_EYE_OUT], face[L_EYE_OUT]]
    for hand in hands:
        if palm_ratio(face, hand, aspect) >= OCCLUSION_PALM_RATIO:
            continue
        for i in FINGERTIPS:
            for a in anchors:
                if math.hypot((hand[i][0] - a[0]) * aspect, hand[i][1] - a[1]) <= radius:
                    return True
    return False


def short_events(times_s: list[float], flags: list[bool], frame_s: float,
                 min_s: float = GLASSES_MIN_S, max_s: float = GLASSES_MAX_S) -> list[Segment]:
    """min_s 이상 max_s 이하로 짧게 나타난 구간만 (안경 고쳐 쓰기처럼 '횟수'로 세는 동작)."""
    segs = to_segments(times_s, flags, frame_s, gap_s=0.2, min_s=min_s)
    return [s for s in segs if s.duration_s <= max_s + 1e-9]


def drop_near(segs: list[Segment], times_s: list[float], flags: list[bool], within_s: float) -> list[Segment]:
    """flags 가 참인 프레임이 구간 앞뒤 within_s 초 안에 있으면 그 구간을 뺀다.

    예: 카메라를 가리기 직전·직후의 손은 아직 작게 잡혀 안경 만지기처럼 보인다(p02 52.4초).
    """
    hits = [t for t, f in zip(times_s, flags) if f]
    return [s for s in segs if not any(s.start_s - within_s <= t <= s.end_s + within_s for t in hits)]


def baseline(values: list[float | None], times_s: list[float], until_s: float) -> float | None:
    """until_s 이전 값들의 중앙값(본인 기준값). 값이 없으면 None."""
    vals = sorted(v for v, t in zip(values, times_s) if v is not None and t < until_s)
    if not vals:
        return None
    mid = len(vals) // 2
    return vals[mid] if len(vals) % 2 else (vals[mid - 1] + vals[mid]) / 2


def count_transitions(flags: list[bool]) -> int:
    """거짓→참으로 바뀐 횟수 (시선이 벗어난 횟수 등)."""
    return sum(1 for a, b in zip(flags, flags[1:]) if not a and b)


def turning_points(times_s: list[float], values: list[float | None], deadband: float,
                   max_gap_s: float | None = None) -> list[float]:
    """방향이 바뀐 시각들. 직전 꼭짓점에서 deadband 이상 반대로 움직여야 전환으로 센다(잡음 무시).

    None(얼굴 미검출)은 건너뛴다. max_gap_s 를 주면 값이 그보다 오래 끊긴 뒤에는 처음부터 다시 센다
    (관측 못 한 틈의 앞뒤를 한 움직임으로 잇지 않는다).
    """
    turns: list[float] = []
    extreme: float | None = None
    direction: int | None = None  # +1 증가 중, -1 감소 중
    extreme_t = 0.0  # extreme 과 같이 채워진다
    last_t: float | None = None
    for t, v in zip(times_s, values):
        if v is None:
            continue
        if max_gap_s is not None and last_t is not None and t - last_t > max_gap_s:
            extreme, direction = None, None
        last_t = t
        if extreme is None:
            extreme, extreme_t = v, t
            continue
        if direction is None:
            if abs(v - extreme) >= deadband:
                direction = 1 if v > extreme else -1
                extreme, extreme_t = v, t
            continue
        if (v - extreme) * direction > 0:  # 같은 방향으로 더 감 → 꼭짓점 갱신
            extreme, extreme_t = v, t
        elif abs(v - extreme) >= deadband:  # 반대로 충분히 돌아옴 → 꼭짓점에서 전환
            turns.append(extreme_t)
            direction = -direction
            extreme, extreme_t = v, t
    return turns


def oscillation_segments(times_s: list[float], values: list[float | None], window_s: float,
                         min_changes: int, min_range: float, deadband: float,
                         max_gap_s: float | None = None) -> list[Segment]:
    """window_s 창 안에 방향 전환이 min_changes 회 이상이고 값 폭이 min_range 를 넘는 구간 (겹치면 합침)."""
    if len(times_s) != len(values):
        raise ValueError("times_s 와 values 의 길이가 다르다")
    turns = turning_points(times_s, values, deadband, max_gap_s)
    hits: list[Segment] = []
    for i, start in enumerate(turns):
        inside = [t for t in turns[i:] if t <= start + window_s]
        if len(inside) < min_changes:
            continue
        end = inside[-1]
        vals = [v for t, v in zip(times_s, values) if v is not None and start <= t <= end]
        if vals and max(vals) - min(vals) > min_range:
            if hits and start <= hits[-1].end_s:
                hits[-1] = Segment(hits[-1].start_s, max(hits[-1].end_s, end))
            else:
                hits.append(Segment(start, end))
    return hits
