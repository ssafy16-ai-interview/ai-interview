"""AI-02: 공개 데이터 DISFA(전문가 FACS 라벨)로 미소·미간 찌푸림 규칙의 문턱값을 정하고 정확도를 잰다.

DISFA 는 사람마다 약 4분(20fps) 영상과 프레임별 AU 세기(0~5)를 준다.
- 미소 = AU12(입꼬리 올림) 세기 2 이상, 찌푸림 = AU4(미간 내림) 세기 2 이상을 정답으로 본다.
- 서비스와 같은 조건으로 뽑는다: 긴 변 640px, 10fps(20fps 영상에서 2프레임마다 1장).
- 학습용 사람으로 문턱값을 정하고, 평가용 사람으로만 점수를 낸다(같은 사람으로 맞추고 재면 과적합).

데이터 이용 조건(연구·비상업, 영상 제3자 제공 금지) 때문에 프레임을 외부 API 로 보내지 않는다.
영상·라벨·추출 결과는 저장소 밖에 둔다.

사용 예:
    python disfa_eval.py extract <영상들...> --out <저장소 밖 폴더>
    python disfa_eval.py evaluate --features <폴더> --labels <labels_rle.txt> --train SN003 SN004 SN018 --test SN017 SN023 SN032
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import time
from pathlib import Path

import cv2
import mediapipe as mp
import numpy as np

import behavior_rules as br
from ai01_timing import create_landmarkers, resize_long_side

LABEL_MIN = 2  # FACS 세기 B(약하지만 분명함) 이상을 "있음"으로 본다


def extract(video: Path, out_dir: Path, step: int, long_side: int) -> Path:
    """영상 프레임 step 장마다 1장씩 표정 수치 52개를 뽑아 <out>/<사람>.npz 로 저장한다."""
    m = re.search(r"SN\d{3}", video.name)
    if not m:
        sys.exit(f"파일 이름에 사람 번호(SN###)가 없음: {video.name}")
    subject = m.group(0)
    cap = cv2.VideoCapture(str(video))
    if not cap.isOpened():
        sys.exit(f"영상을 열 수 없음: {video.name}")
    fps = cap.get(cv2.CAP_PROP_FPS) or 20.0
    face_lm, hand_lm = create_landmarkers(face_extras=True)
    hand_lm.close()
    names: list[str] = []
    rows, idx = [], []
    i = 0
    t_infer = 0.0
    while True:
        ok, frame = cap.read()
        if not ok:
            break
        if i % step == 0:
            rgb = cv2.cvtColor(resize_long_side(frame, long_side), cv2.COLOR_BGR2RGB)
            t0 = time.perf_counter()
            r = face_lm.detect_for_video(mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb), int(i * 1000 / fps))
            t_infer += time.perf_counter() - t0
            if r.face_blendshapes:
                cats = r.face_blendshapes[0]
                if not names:
                    names = [c.category_name for c in cats]
                rows.append([c.score for c in cats])
            else:
                rows.append([np.nan] * (len(names) or 52))
            idx.append(i)
        i += 1
    cap.release()
    face_lm.close()
    out_dir.mkdir(parents=True, exist_ok=True)
    path = out_dir / f"{subject}.npz"
    np.savez_compressed(path, frame=np.array(idx), scores=np.array(rows, dtype=np.float32), names=np.array(names))
    print(f"{subject}: 프레임 {i}개 중 {len(idx)}개 분석, 얼굴 추론 평균 {t_infer / max(len(idx), 1) * 1000:.1f}ms")
    return path


def load_labels(path: Path) -> dict[str, np.ndarray]:
    """labels_rle.txt ("SN003_au12|0x87 1x24 ...") → {"SN003_au12": 프레임별 세기 배열}."""
    out = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        key, rle = line.split("|")
        vals = []
        for tok in rle.split():
            v, n = tok.split("x")
            vals.extend([int(v)] * int(n))
        out[key] = np.array(vals)
    return out


def subject_data(feat_dir: Path, labels: dict, subject: str, au: int, score_fn, baseline_frames: int = 0):
    d = np.load(feat_dir / f"{subject}.npz")
    names = [str(n) for n in d["names"]]
    scores = d["scores"]
    lab = labels[f"{subject}_au{au}"]
    keep = (d["frame"] < len(lab)) & ~np.isnan(scores[:, 0])
    s = np.array([score_fn(dict(zip(names, row))) for row in scores[keep]])
    if baseline_frames:  # 영상 앞부분 중앙값을 빼서 본인 기준 대비로 본다 (서비스 캘리브레이션 3초)
        s = s - np.median(s[:baseline_frames])
    y = lab[d["frame"][keep]] >= LABEL_MIN
    return s, y, int((~keep).sum())


def prf(pred: np.ndarray, y: np.ndarray) -> dict:
    tp, fp, fn = int((pred & y).sum()), int((pred & ~y).sum()), int((~pred & y).sum())
    p = tp / (tp + fp) if tp + fp else 0.0
    r = tp / (tp + fn) if tp + fn else 0.0
    return {"precision": round(p, 3), "recall": round(r, 3), "f1": round(2 * p * r / (p + r), 3) if p + r else 0.0}


def best_threshold(s: np.ndarray, y: np.ndarray) -> float:
    grid = np.round(np.arange(0.02, 0.95, 0.01), 2)
    return float(max(grid, key=lambda th: prf(s >= th, y)["f1"]))


def evaluate(args) -> dict:
    labels = load_labels(args.labels)
    # (AU, 점수 함수, 규칙의 현재 문턱값, 기준값 프레임 수: 0 = 절대값, 30 = 앞 3초 중앙값 대비)
    targets = {
        "smile": (12, lambda b: br.blend_scores(b)["smile"], br.SMILE_SCORE, 0),
        "brow_down": (4, lambda b: br.blend_scores(b)["brow_down"], br.BROW_DOWN_DELTA, 30),
    }
    report = {}
    for name, (au, fn, current, base_n) in targets.items():
        def load(subj):
            return subject_data(args.features, labels, subj, au, fn, base_n)
        tr = [load(s) for s in args.train]
        s_tr = np.concatenate([x[0] for x in tr])
        y_tr = np.concatenate([x[1] for x in tr])
        th = best_threshold(s_tr, y_tr)
        res = {"label": f"AU{au} >= {LABEL_MIN}", "baseline_frames": base_n, "current_threshold": current,
               "fitted_threshold": th, "train_f1": prf(s_tr >= th, y_tr)["f1"], "test": {}}
        te = {subj: load(subj) for subj in args.test}
        for subj, (s, y, dropped) in te.items():
            res["test"][subj] = {
                "frames": int(len(y)), "no_face": dropped,
                "fitted": prf(s >= th, y), "current": prf(s >= current, y),
                "true_ratio": round(float(y.mean()), 3), "pred_ratio": round(float((s >= current).mean()), 3),
            }
        s_te = np.concatenate([x[0] for x in te.values()])
        y_te = np.concatenate([x[1] for x in te.values()])
        res["test_all"] = {"fitted": prf(s_te >= th, y_te), "current": prf(s_te >= current, y_te)}
        report[name] = res
    print(json.dumps(report, ensure_ascii=False, indent=1))
    return report


def main() -> int:
    ap = argparse.ArgumentParser(description="DISFA 로 미소·찌푸림 문턱값 맞추기와 평가")
    sub = ap.add_subparsers(dest="cmd", required=True)
    e = sub.add_parser("extract")
    e.add_argument("videos", type=Path, nargs="+")
    e.add_argument("--out", type=Path, required=True)
    e.add_argument("--step", type=int, default=2, help="20fps 원본에서 N 프레임마다 1장 (2 = 10fps)")
    e.add_argument("--long-side", type=int, default=640)
    v = sub.add_parser("evaluate")
    v.add_argument("--features", type=Path, required=True)
    v.add_argument("--labels", type=Path, required=True)
    v.add_argument("--train", nargs="+", required=True)
    v.add_argument("--test", nargs="+", required=True)
    v.add_argument("--save", type=Path)
    args = ap.parse_args()
    if args.cmd == "extract":
        for video in args.videos:
            extract(video, args.out, args.step, args.long_side)
    else:
        if set(args.train) & set(args.test):
            ap.error("학습용과 평가용 사람이 겹친다")
        report = evaluate(args)
        if args.save:
            args.save.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())
