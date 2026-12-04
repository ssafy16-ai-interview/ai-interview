"""프레임 하나의 랜드마크 → 행동 판정에 쓰는 값 한 줄(row).

MediaPipe 결과 객체가 아니라 좌표·숫자만 받아서 MediaPipe 없이 테스트할 수 있다.
"""

from __future__ import annotations

from app.detectors import rules as br

Point = tuple[float, float]


def frame_row(t_s: float, face: list[Point] | None, hands: list[list[Point]], aspect: float,
              matrix=None, blendshapes: dict[str, float] | None = None) -> dict:
    """t_s: 녹화 시작 기준 초. face: 얼굴 랜드마크 478개(없으면 None). hands: 손마다 관절 21개.

    matrix: 얼굴 자세 4×4 행렬(없으면 None). blendshapes: 표정 수치 이름 → 값.
    얼굴이 없으면 {"t", "face": False} 만 돌려준다. 그 프레임은 관측 못 함으로 다룬다(POL-20).
    """
    row: dict = {"t": round(t_s, 3), "face": bool(face)}
    if not face:
        return row
    pitch, yaw, roll = br.euler_deg(matrix) if matrix is not None else (None, None, None)
    scores = br.blend_scores(blendshapes) if blendshapes else {}
    state = br.hand_face_state(face, hands, aspect)
    x0, _, x1, _ = br._box(face)
    row.update({
        "cx": (x0 + x1) / 2, "fw": x1 - x0,  # body_sway 용 얼굴 중심·폭
        "pitch": pitch, "yaw": yaw, "roll": roll, "gaze": br.gaze_ratio(face),
        "gaze_v": br.gaze_vertical_ratio(face), **scores,
        "near": state["near"], "occlusion": state["occlusion"],
        "region": state["region"], "points": state["points"],
        "hair": br.hair_touch(face, hands, aspect), "glasses": br.glasses_touch(face, hands, aspect),
    })
    return row
