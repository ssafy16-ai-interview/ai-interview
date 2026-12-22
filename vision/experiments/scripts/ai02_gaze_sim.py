"""AI-02 11차: 시선(GAZE_AWAY) 규칙이 눈만 돌린 짧은 시선을 언제 잡는지 합성 행으로 잰다.

얼굴·MediaPipe 없이 서비스 코드 observe() 를 그대로 돌린다. 머리 각도는 그대로 두고 홍채 가로 비율만 바꿔
결합 각도(GAZE_H_COEF)를 원하는 값으로 만든다. 실제 얼굴의 재현율·오탐이 아니라 "규칙 논리"의 결과다.

사용 예 (vision 폴더에서):
    .venv/Scripts/python experiments/scripts/ai02_gaze_sim.py
"""

from __future__ import annotations

import math
import random
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))  # vision/ (app 패키지)

from app.detectors import rules as br  # noqa: E402
from app.pipelines.nonverbal import observe  # noqa: E402

FPS = 10
NOISE_DEG = 2.0  # 프레임마다 결합 각도에 더하는 가우스 잡음 [가정]
TRIALS = 40


def row(t: float, gaze_deg: float = 0.0, yaw: float = 0.0, near: bool = False) -> dict:
    return {"t": round(t, 3), "face": True, "yaw": yaw, "pitch": 0.0, "roll": 0.0,
            "gaze": 0.5 + gaze_deg / br.GAZE_H_COEF["gaze"], "gaze_v": 0.5, "look_down": 0.1, "look_up": 0.1,
            "look_lr": 0.0, "brow_down": 0.1, "smile": 0.0, "cx": 0.5, "fw": 0.2, "near": near,
            "occlusion": False, "region": "eyes" if near else None, "points": 5 if near else 0,
            "hair": False, "glasses": False}


def glance(angle: float, dur: float, rng: random.Random, total: float = 15.0, start: float = 6.0) -> list[dict]:
    """0~3초 기준값, start 초부터 dur 초 동안 눈만 angle° 옆을 본다."""
    return [row(i / FPS, (angle if start <= i / FPS < start + dur - 1e-9 else 0.0) + rng.gauss(0, NOISE_DEG))
            for i in range(int(total * FPS))]


def gaze_spans(rows: list[dict], h_deg: float | None = None, min_s: float | None = None) -> list[tuple[int, int]]:
    old = br.GAZE_OFF_H_DEG, br.GAZE_OFF_MIN_S
    br.GAZE_OFF_H_DEG = old[0] if h_deg is None else h_deg
    br.GAZE_OFF_MIN_S = old[1] if min_s is None else min_s
    try:
        return [(e["start_ms"], e["end_ms"]) for e in observe(rows)["events"] if e["type"] == "GAZE_AWAY"]
    finally:
        br.GAZE_OFF_H_DEG, br.GAZE_OFF_MIN_S = old


def recall_grid() -> None:
    cols = [(a, d) for a in (14, 16, 18, 25) for d in (0.8, 1.0, 1.5)]
    print(f"## 1. 눈만 돌린 시선 검출률 (10fps, 잡음 {NOISE_DEG}°, {TRIALS}회)")
    print("| 가로 문턱 / 최소 시간 | " + " | ".join(f"{a}° {d}초" for a, d in cols) + " |")
    for h in (10.0, 12.0, 15.0):
        for m in (0.8, 1.0, 1.2):
            cells = []
            for a, d in cols:
                rng = random.Random(1000 + a * 10 + int(d * 10))
                cells.append(sum(bool(gaze_spans(glance(a, d, rng), h, m)) for _ in range(TRIALS)) / TRIALS)
            print(f"| {h:.0f}° / {m}초 | " + " | ".join(f"{c:.2f}" for c in cells) + " |")


def split_cases() -> None:
    print("\n## 2. 2초 시선 가운데 고개·손 프레임")
    rows = []
    for i in range(150):  # 결합 35°, 가운데 0.5초만 고개 27°(고개 돌림 문턱 25° 이상)
        on, peak = 60 <= i < 80, 67 <= i < 72
        yaw = (27.0 if peak else 15.0) if on else 0.0
        rows.append(row(i / FPS, 35.0 - br.GAZE_H_COEF["yaw"] * yaw if on else 0.0, yaw))
    turns = [e for e in observe(rows)["events"] if e["type"] == "HEAD_TURN"]
    print("고개 0.5초:", {m: gaze_spans(rows, min_s=m) for m in (1.2, 1.0, 0.8)}, "HEAD_TURN", len(turns))
    rows = [row(i / FPS, 25.0 if 60 <= i < 80 else 0.0, near=67 <= i < 73) for i in range(150)]
    print("손 0.6초:", {m: gaze_spans(rows, min_s=m) for m in (1.2, 1.0, 0.8)})


def baseline_cases() -> None:
    print("\n## 3. 기준값 3초 중 일부를 옆(25°)으로 봄, 6~8초에 다시 옆을 봄")
    for frac in (0.3, 0.5, 0.7):
        n = int(3 * FPS * frac)
        rows = [row(i / FPS, 25.0 if (i < n or 60 <= i < 80) else 0.0) for i in range(150)]
        print(f"{frac:.0%}:", gaze_spans(rows))


def geometry() -> None:
    print("\n## 4. 눈만 θ 돌릴 때 결합 각도 (추정: 홍채-회전 중심 10mm, 눈꼬리 사이 29mm, look_lr 항 제외)")
    for theta in (10, 15, 20, 25, 30, 35):
        print(f"눈 {theta}° → {br.GAZE_H_COEF['gaze'] * 10 * math.sin(math.radians(theta)) / 29:.1f}°")
    print("노트북 기하 (카메라 화면 위 가운데, 거리 55cm 가정)")
    for name, x in (("14인치 화면 가장자리", 15.5), ("15.6인치 화면 가장자리", 17.3), ("14인치 화면 옆 칸 중심", 11.0),
                    ("14인치 옆 7cm 물건", 22.5), ("14인치 옆 20cm 메모", 35.5)):
        print(f"{name}: {math.degrees(math.atan2(x, 55)):.1f}°")


if __name__ == "__main__":
    recall_grid()
    split_cases()
    baseline_cases()
    geometry()
