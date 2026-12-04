"""AI-02: C-3 행동(고개 돌림·숙임, 시선, 머리 만지기, 안경, 표정)의 프레임별 값과 후보 구간을 뽑는다.

- 얼굴은 10fps(표정 수치·머리 자세 행렬 포함), 손은 5fps(직전 결과 유지).
- 본인 기준값: 영상 앞 --baseline-s 초의 중앙값 (C-1 캘리브레이션 대용).
- 출력(--out/<영상 이름>/, 저장소 밖):
  - features.json: 프레임별 값, 기준값, 행동별 구간, 표정 요약
  - <행동>/candidates.json + 프레임 JPEG: ai02_judge.py 로 교차 검수할 수 있는 형식

사용 예:
    vision/.venv/Scripts/python vision/experiments/scripts/ai02_features.py <영상> --out <저장소 밖 폴더>
"""

from __future__ import annotations

import argparse
import json
import random
import sys
from pathlib import Path

import cv2
import mediapipe as mp

import behavior_rules as br  # vision/ 를 sys.path 에 넣는다(app 패키지)
from app.detectors.frame import frame_row
from app.pipelines.nonverbal import behaviors
from ai01_timing import create_landmarkers, resize_long_side
from ai02_candidates import save_frames


def analyze(video: Path, fps: float, long_side: int, hand_every: int) -> list[dict]:
    cap = cv2.VideoCapture(str(video))
    if not cap.isOpened():
        sys.exit(f"영상을 열 수 없음: {video.name}")
    face_lm, hand_lm = create_landmarkers(face_extras=True)
    interval_ms, next_ms, last_ts, n = 1000.0 / fps, 0.0, -1, 0
    hands: list = []
    rows = []
    while True:
        ok, frame = cap.read()
        if not ok:
            break
        pos = cap.get(cv2.CAP_PROP_POS_MSEC)
        if pos + 1e-6 < next_ms:
            continue
        next_ms += interval_ms
        rgb = cv2.cvtColor(resize_long_side(frame, long_side), cv2.COLOR_BGR2RGB)
        aspect = rgb.shape[1] / rgb.shape[0]
        image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
        ts = max(int(pos), last_ts + 1)
        last_ts = ts
        fr = face_lm.detect_for_video(image, ts)
        if n % hand_every == 0:
            hr = hand_lm.detect_for_video(image, ts)
            hands = [[(p.x, p.y) for p in h] for h in hr.hand_landmarks]
        n += 1
        face = [(p.x, p.y) for p in fr.face_landmarks[0]] if fr.face_landmarks else None
        matrix = fr.facial_transformation_matrixes[0] if fr.facial_transformation_matrixes else None
        blends = {c.category_name: c.score for c in fr.face_blendshapes[0]} if fr.face_blendshapes else None
        row = frame_row(pos / 1000.0, face, hands, aspect, matrix, blends)
        rows.append(row)
    cap.release()
    face_lm.close()
    hand_lm.close()
    return rows


def negatives(rows, flag, avoid, count, length_s, rng):
    t = [r["t"] for r in rows]
    ok = [i for i, r in enumerate(rows) if r["face"] and not flag[i]]
    picked: list[br.Segment] = []
    for i in rng.sample(ok, len(ok)):
        seg = br.Segment(t[i], t[i] + length_s)
        if any(seg.start_s < a.end_s + 1 and a.start_s - 1 < seg.end_s for a in avoid + picked):
            continue
        idx = [j for j, tt in enumerate(t) if seg.start_s <= tt < seg.end_s]
        if idx and all(rows[j]["face"] and not flag[j] for j in idx):
            picked.append(seg)
        if len(picked) >= count:
            break
    return sorted(picked, key=lambda s: s.start_s)


def main() -> int:
    ap = argparse.ArgumentParser(description="AI-02 C-3 행동 값·후보 구간 추출")
    ap.add_argument("video", type=Path)
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--fps", type=float, default=10.0)
    ap.add_argument("--hand-every", type=int, default=2)
    ap.add_argument("--long-side", type=int, default=640)
    ap.add_argument("--baseline-s", type=float, default=3.0)
    ap.add_argument("--negatives", type=int, default=4)
    ap.add_argument("--seed", type=int, default=0)
    args = ap.parse_args()
    if not args.video.is_file():
        ap.error(f"파일 없음: {args.video}")

    rows = analyze(args.video, args.fps, args.long_side, args.hand_every)
    segs, summary, flags = behaviors(rows, args.baseline_s, 1.0 / args.fps)
    out = args.out / args.video.stem
    out.mkdir(parents=True, exist_ok=True)
    rng = random.Random(args.seed)
    for name, ss in segs.items():
        bdir = out / name
        bdir.mkdir(exist_ok=True)
        negs = negatives(rows, flags[name], ss, args.negatives, 1.5, rng)
        items = []
        for kind, group in (("candidate", ss), ("negative", negs)):
            for i, seg in enumerate(group):
                sid = f"{kind[:3]}{i:02d}"
                items.append({"id": sid, "kind": kind, "start_s": round(seg.start_s, 2),
                              "end_s": round(seg.end_s, 2), "rule_region": None, "rule_max_points": 0,
                              "frames": save_frames(args.video, seg, bdir, sid, args.long_side)})
        (bdir / "candidates.json").write_text(json.dumps(
            {"video": args.video.name, "rubric": br.RUBRIC_VERSION, "behavior": name, "items": items},
            ensure_ascii=False, indent=2), encoding="utf-8")
    (out / "features.json").write_text(json.dumps(
        {"video": args.video.name, "rubric": br.RUBRIC_VERSION, "summary": summary,
         "segments": {k: [[round(s.start_s, 2), round(s.end_s, 2)] for s in v] for k, v in segs.items()},
         "rows": rows}, ensure_ascii=False), encoding="utf-8")

    print(json.dumps(summary, ensure_ascii=False, indent=1))
    for k, v in segs.items():
        print(f"{k:14s} {len(v)}개  " + ", ".join(f"{s.start_s:.1f}~{s.end_s:.1f}" for s in v[:8]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
