"""AI-02: 영상에서 hand_near_face 후보 구간을 뽑고, 구간마다 검수용 프레임을 저장한다.

C-1 규칙(behavior_rules.RUBRIC_VERSION)으로 프레임 상태를 정하고 구간으로 묶는다. 검수(사람·다른 모델)를 위해
- candidate: 규칙을 통과한 구간
- short: 손이 얼굴 근처에 갔지만 최소 지속 시간보다 짧은 구간 (놓침 확인용)
- occlusion: 손이 카메라 앞을 가린 구간 (제외 규칙 확인용)
- negative: 손이 얼굴 근처에 없던 무작위 구간 (잘못 잡음 확인용이 아니라 놓침 확인용)
을 함께 낸다. 프레임 JPEG와 candidates.json 은 --out(저장소 밖)에 쓴다.

사용 예:
    vision/.venv/Scripts/python vision/experiments/scripts/ai02_candidates.py <영상> --out <저장소 밖 폴더>
"""

from __future__ import annotations

import argparse
import json
import random
import sys
from pathlib import Path

import cv2
import mediapipe as mp

import behavior_rules as br
from ai01_timing import create_landmarkers, resize_long_side

FRAMES_PER_SEGMENT = 4


def analyze(video: Path, fps: float, long_side: int, hand_every: int):
    cap = cv2.VideoCapture(str(video))
    if not cap.isOpened():
        sys.exit(f"영상을 열 수 없음: {video.name}")
    face_lm, hand_lm = create_landmarkers()
    interval_ms, next_ms, last_ts, n = 1000.0 / fps, 0.0, -1, 0
    hands: list = []
    times, states = [], []
    while True:
        ok, frame = cap.read()
        if not ok:
            break
        pos = cap.get(cv2.CAP_PROP_POS_MSEC)
        if pos + 1e-6 < next_ms:
            continue
        next_ms += interval_ms
        rgb = cv2.cvtColor(resize_long_side(frame, long_side), cv2.COLOR_BGR2RGB)
        image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
        ts = max(int(pos), last_ts + 1)
        last_ts = ts
        fr = face_lm.detect_for_video(image, ts)
        face = [(p.x, p.y) for p in fr.face_landmarks[0]] if fr.face_landmarks else None
        if n % hand_every == 0:  # 건너뛴 프레임은 직전 손 결과 유지 (AI-01 3차)
            hr = hand_lm.detect_for_video(image, ts)
            hands = [[(p.x, p.y) for p in h] for h in hr.hand_landmarks]
        s = br.hand_face_state(face, hands, aspect=rgb.shape[1] / rgb.shape[0])
        s["face"] = face is not None
        times.append(pos / 1000.0)
        states.append(s)
        n += 1
    cap.release()
    face_lm.close()
    hand_lm.close()
    return times, states


def region_of(times, states, seg) -> tuple[str | None, int]:
    inside = [s for t, s in zip(times, states) if seg.start_s <= t < seg.end_s and s["near"]]
    if not inside:
        return None, 0
    regions = [s["region"] for s in inside]
    return max(set(regions), key=regions.count), max(s["points"] for s in inside)


def pick_negatives(times, states, avoid, count: int, length_s: float, rng: random.Random):
    """얼굴은 보이고 손이 얼굴 근처에 없던 구간을 무작위로 고른다. avoid 구간과 1초 이상 떨어지게."""
    ok_times = [t for t, s in zip(times, states) if s["face"] and not s["near"] and not s["occlusion"]]
    picked: list[br.Segment] = []
    for t in rng.sample(ok_times, len(ok_times)):
        seg = br.Segment(t, t + length_s)
        if any(seg.start_s < a.end_s + 1 and a.start_s - 1 < seg.end_s for a in avoid + picked):
            continue
        inside = [s for tt, s in zip(times, states) if seg.start_s <= tt < seg.end_s]
        if inside and all(s["face"] and not s["near"] for s in inside):
            picked.append(seg)
        if len(picked) >= count:
            break
    return sorted(picked, key=lambda s: s.start_s)


def save_frames(video: Path, seg: br.Segment, out_dir: Path, seg_id: str, long_side: int) -> list[str]:
    cap = cv2.VideoCapture(str(video))
    names = []
    for k in range(FRAMES_PER_SEGMENT):
        t = seg.start_s + (k + 0.5) * seg.duration_s / FRAMES_PER_SEGMENT
        cap.set(cv2.CAP_PROP_POS_MSEC, t * 1000.0)
        ok, frame = cap.read()
        if not ok:
            continue
        name = f"{seg_id}_{k}.jpg"
        cv2.imwrite(str(out_dir / name), resize_long_side(frame, long_side), [cv2.IMWRITE_JPEG_QUALITY, 85])
        names.append(name)
    cap.release()
    return names


def main() -> int:
    ap = argparse.ArgumentParser(description="AI-02 hand_near_face 후보 구간 추출")
    ap.add_argument("video", type=Path)
    ap.add_argument("--out", type=Path, required=True, help="프레임·JSON 저장 폴더 (저장소 밖)")
    ap.add_argument("--fps", type=float, default=10.0)
    ap.add_argument("--hand-every", type=int, default=2)
    ap.add_argument("--long-side", type=int, default=640)
    ap.add_argument("--negatives", type=int, default=6)
    ap.add_argument("--seed", type=int, default=0)
    args = ap.parse_args()
    if not args.video.is_file():
        ap.error(f"파일 없음: {args.video}")

    times, states = analyze(args.video, args.fps, args.long_side, args.hand_every)
    frame_s = 1.0 / args.fps
    near = [s["near"] for s in states]
    candidates = br.to_segments(times, near, frame_s)
    all_near = br.to_segments(times, near, frame_s, min_s=0.0)
    shorts = [s for s in all_near if not any(s.start_s < c.end_s and c.start_s < s.end_s for c in candidates)
              and s.duration_s >= 0.3]
    occl = br.to_segments(times, [s["occlusion"] for s in states], frame_s, min_s=0.3)
    negatives = pick_negatives(times, states, candidates + shorts + occl, args.negatives, 1.5,
                               random.Random(args.seed))

    out = args.out / args.video.stem
    out.mkdir(parents=True, exist_ok=True)
    items = []
    for kind, segs in (("candidate", candidates), ("short", shorts), ("occlusion", occl), ("negative", negatives)):
        for i, seg in enumerate(segs):
            seg_id = f"{kind[:3]}{i:02d}"
            region, points = region_of(times, states, seg)
            items.append({
                "id": seg_id, "kind": kind,
                "start_s": round(seg.start_s, 2), "end_s": round(seg.end_s, 2),
                "rule_region": region, "rule_max_points": points,
                "frames": save_frames(args.video, seg, out, seg_id, args.long_side),
            })
    report = {
        "video": args.video.name, "rubric": br.RUBRIC_VERSION, "behavior": "hand_near_face",
        "settings": {"fps": args.fps, "hand_every": args.hand_every, "long_side": args.long_side,
                     "min_points": br.MIN_POINTS_INSIDE, "margin": br.FACE_BOX_MARGIN,
                     "occlusion_palm_ratio": br.OCCLUSION_PALM_RATIO,
                     "min_duration_s": br.MIN_DURATION_S, "gap_merge_s": br.GAP_MERGE_S},
        "face_ratio": round(sum(s["face"] for s in states) / len(states), 3) if states else None,
        "items": items,
    }
    (out / "candidates.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    for it in items:
        print(f"{it['id']}  {it['kind']:9s} {it['start_s']:6.2f}~{it['end_s']:6.2f}s  "
              f"region={it['rule_region']}  points={it['rule_max_points']}")
    print(f"→ {out / 'candidates.json'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
