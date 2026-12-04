"""AI-02: 공개 데이터 MPIIFaceGaze 로 시선 지표(gaze_ratio·look_down)가 실제 시선 각도를 따라가는지 잰다.

MPIIFaceGaze: 노트북 웹캠으로 15명이 화면 위 점을 보는 사진과, 사진마다 얼굴 중심(fc)·시선 목표(gt)의
카메라 좌표(mm)를 준다(CC BY-NC-SA 4.0). 서비스 조건(노트북 웹캠, 화면을 보며 말함)과 같다.

정답 각도: 얼굴에서 카메라로 가는 방향(-fc) 대비 시선 방향(gt - fc)이
- 가로로 몇 도(+ = 사람 기준 오른쪽이 아니라 화면 기준 오른쪽, 카메라 x 축)
- 세로로 몇 도(+ = 아래, 카메라 y 축이 아래 방향) 벗어났는지.

학습용 사람으로 "지표 → 각도" 직선을 맞추고, 평가용 사람으로 오차와 "카메라를 보는지" 판정 정확도를 잰다.
사진은 저장소 밖에 두고 외부 API 로 보내지 않는다.

사용 예:
    python mpii_gaze_eval.py <MPIIFaceGaze 폴더> --per-person 150 --out <저장소 밖 json>
"""

from __future__ import annotations

import argparse
import json
import math
import random
import sys
import time
from pathlib import Path

import cv2
import mediapipe as mp
import numpy as np
from mediapipe.tasks import python as mp_tasks
from mediapipe.tasks.python import vision

import behavior_rules as br
from ai01_timing import MODEL_DIR, resize_long_side

LOOKING_AT_CAMERA_DEG = 10.0  # 정답 기준: 카메라 방향에서 10° 안이면 "카메라를 봄" [임시]


def direction_deg(v) -> tuple[float, float]:
    """카메라 좌표(x 오른쪽, y 아래, z 앞) 벡터의 (가로°, 세로°). 카메라를 향하는 쪽(-z)이 0°, 세로 + = 아래."""
    return (math.degrees(math.atan2(v[0], -v[2])),
            math.degrees(math.atan2(v[1], math.hypot(v[0], v[2]))))


def true_angles(fc: np.ndarray, gt: np.ndarray) -> tuple[float, float]:
    """얼굴→카메라 방향(-fc) 대비 시선(gt - fc)이 벗어난 (가로°, 세로°). 카메라를 정확히 보면 (0, 0)."""
    gh, gv = direction_deg(gt - fc)
    ch, cv = direction_deg(-fc)
    return gh - ch, gv - cv


def parse_annotation(line: str):
    t = line.split()
    return t[0], np.array(t[21:24], dtype=float), np.array(t[24:27], dtype=float)


def landmarker():
    return vision.FaceLandmarker.create_from_options(vision.FaceLandmarkerOptions(
        base_options=mp_tasks.BaseOptions(model_asset_path=str(MODEL_DIR / "face_landmarker.task")),
        running_mode=vision.RunningMode.IMAGE, num_faces=1, output_face_blendshapes=True,
        output_facial_transformation_matrixes=True))


def collect(root: Path, per_person: int, seed: int) -> list[dict]:
    rng = random.Random(seed)
    lm = landmarker()
    rows, t_sum = [], 0.0
    for pdir in sorted(p for p in root.iterdir() if p.is_dir() and p.name.startswith("p")):
        lines = (pdir / f"{pdir.name}.txt").read_text().splitlines()
        for line in rng.sample(lines, min(per_person, len(lines))):
            rel, fc, gt = parse_annotation(line)
            img = cv2.imread(str(pdir / rel))
            if img is None:
                continue
            rgb = cv2.cvtColor(resize_long_side(img, 640), cv2.COLOR_BGR2RGB)
            t0 = time.perf_counter()
            r = lm.detect(mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb))
            t_sum += time.perf_counter() - t0
            h, v = true_angles(fc, gt)
            row = {"person": pdir.name, "true_h": h, "true_v": v, "face": bool(r.face_landmarks)}
            if r.face_landmarks:
                face = [(p.x, p.y) for p in r.face_landmarks[0]]
                b = {c.category_name: c.score for c in r.face_blendshapes[0]}
                s = br.blend_scores(b)
                pitch, yaw, _ = br.euler_deg(r.facial_transformation_matrixes[0])
                row.update({"gaze": br.gaze_ratio(face), "gaze_v": br.gaze_vertical_ratio(face),
                            "pitch": pitch, "yaw": yaw,
                            "look_down": s["look_down"], "look_up": s["look_up"],
                            "look_lr": s["look_lr"]})
            rows.append(row)
    lm.close()
    print(f"사진 {len(rows)}장, 얼굴 추론 평균 {t_sum / max(len(rows), 1) * 1000:.1f}ms")
    return rows


# 각도를 맞출 입력 조합. 정답 시선 = 머리 방향 + 눈 방향이라 머리 각도를 넣은 조합과 비교한다
MODELS = {
    "vertical": ("true_v", {
        "eye_blend": ["look_vert"],
        "eye_iris": ["gaze_v"],
        "head_only": ["pitch"],
        "head+eye": ["pitch", "gaze_v", "look_vert"],
    }),
    "horizontal": ("true_h", {
        "eye_iris": ["gaze"],
        "head_only": ["yaw"],
        "head+eye": ["yaw", "gaze", "look_lr"],
    }),
}


def design(rows: list[dict], cols: list[str]) -> np.ndarray:
    return np.column_stack([np.array([r[c] for r in rows], dtype=float) for c in cols] + [np.ones(len(rows))])


def fit(rows: list[dict], cols: list[str], target: str) -> np.ndarray:
    """최소제곱 직선(다변수). 반환: 계수(마지막이 절편)."""
    coef, *_ = np.linalg.lstsq(design(rows, cols), np.array([r[target] for r in rows]), rcond=None)
    return coef


def evaluate(rows: list[dict], test_people: set[str]) -> dict:
    ok = [dict(r, look_vert=r["look_down"] - r["look_up"]) for r in rows
          if r["face"] and r.get("gaze") is not None and r.get("gaze_v") is not None]
    tr = [r for r in ok if r["person"] not in test_people]
    te = [r for r in ok if r["person"] in test_people]
    out = {"images": len(rows), "usable": len(ok), "train_people": sorted({r["person"] for r in tr}),
           "test_people": sorted(test_people)}
    best_pred = {}
    for axis, (target, models) in MODELS.items():
        true = np.array([r[target] for r in te])
        res = {"true_range_deg": [round(float(true.min()), 1), round(float(true.max()), 1)],
               "mae_if_always_train_mean": round(float(np.mean(np.abs(true - np.mean([r[target] for r in tr])))), 2)}
        for name, cols in models.items():
            pred = design(te, cols) @ fit(tr, cols, target)
            res[name] = {"mae_deg": round(float(np.mean(np.abs(pred - true))), 2),
                         "corr": round(float(np.corrcoef(pred, true)[0, 1]), 3)}
            if name == "head+eye":
                best_pred[axis] = pred
        out[axis] = res
    # "카메라를 봄"(가로·세로 모두 10° 안) 판정. 전부 "안 봄"이라고 답하는 기준선과 비교한다
    lim = LOOKING_AT_CAMERA_DEG
    true_cam = np.array([abs(r["true_v"]) <= lim and abs(r["true_h"]) <= lim for r in te])
    pred_cam = (np.abs(best_pred["vertical"]) <= lim) & (np.abs(best_pred["horizontal"]) <= lim)
    out["looking_at_camera"] = {"true_rate": round(float(true_cam.mean()), 3),
                                "accuracy": round(float((true_cam == pred_cam).mean()), 3),
                                "majority_baseline": round(float(max(true_cam.mean(), 1 - true_cam.mean())), 3),
                                **{k: v for k, v in zip(("precision", "recall"), _pr(pred_cam, true_cam))}}
    return out


def _pr(pred: np.ndarray, y: np.ndarray) -> tuple[float, float]:
    tp = int((pred & y).sum())
    return (round(tp / max(int(pred.sum()), 1), 3), round(tp / max(int(y.sum()), 1), 3))


def main() -> int:
    ap = argparse.ArgumentParser(description="MPIIFaceGaze 로 시선 지표 검증")
    ap.add_argument("root", type=Path, help="p00~p14 폴더가 있는 곳")
    ap.add_argument("--per-person", type=int, default=150)
    ap.add_argument("--test", nargs="+", default=["p10", "p11", "p12", "p13", "p14"])
    ap.add_argument("--seed", type=int, default=0)
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()
    if not args.root.is_dir():
        ap.error(f"폴더 없음: {args.root}")
    rows = collect(args.root, args.per_person, args.seed)
    report = evaluate(rows, set(args.test))
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps({"report": report, "rows": rows}, ensure_ascii=False), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=1))
    return 0


if __name__ == "__main__":
    sys.exit(main())
