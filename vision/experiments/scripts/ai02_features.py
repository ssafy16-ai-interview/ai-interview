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
import statistics
import sys
from pathlib import Path

import cv2
import mediapipe as mp

import behavior_rules as br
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
        row = {"t": round(pos / 1000.0, 3), "face": bool(fr.face_landmarks)}
        if fr.face_landmarks:
            face = [(p.x, p.y) for p in fr.face_landmarks[0]]
            pitch, yaw, roll = br.euler_deg(fr.facial_transformation_matrixes[0]) \
                if fr.facial_transformation_matrixes else (None, None, None)
            scores = br.blend_scores({c.category_name: c.score for c in fr.face_blendshapes[0]}) \
                if fr.face_blendshapes else {}
            state = br.hand_face_state(face, hands, aspect)
            x0, _, x1, _ = br._box(face)
            row.update({
                "cx": (x0 + x1) / 2, "fw": x1 - x0,  # body_sway 용 얼굴 중심·폭
                "pitch": pitch, "yaw": yaw, "roll": roll, "gaze": br.gaze_ratio(face),
                "gaze_v": br.gaze_vertical_ratio(face), **scores,
                "near": state["near"], "occlusion": state["occlusion"],
                "hair": br.hair_touch(face, hands, aspect), "glasses": br.glasses_touch(face, hands, aspect),
            })
        rows.append(row)
    cap.release()
    face_lm.close()
    hand_lm.close()
    return rows


def dist(values) -> dict | None:
    vals = [v for v in values if v is not None]
    if not vals:
        return None
    q = statistics.quantiles(vals, n=20) if len(vals) >= 20 else [min(vals)] * 19
    return {"min": round(min(vals), 3), "p5": round(q[0], 3), "median": round(statistics.median(vals), 3),
            "p95": round(q[-1], 3), "max": round(max(vals), 3)}


def behaviors(rows: list[dict], baseline_s: float, frame_s: float) -> tuple[dict, dict, dict]:
    t = [r["t"] for r in rows]
    get = lambda k: [r.get(k) for r in rows]  # noqa: E731
    for r in rows:  # 세로 눈 방향 = 아래 보기 − 위 보기
        r["look_vert"] = (r["look_down"] - r["look_up"]) if r.get("look_down") is not None else None
    base = {k: br.baseline(get(k), t, baseline_s)
            for k in ("yaw", "pitch", "gaze", "look_lr", "gaze_v", "look_vert", "brow_down")}

    def delta(k):
        b = base[k]
        return [None if (v is None or b is None) else v - b for v in get(k)]

    d_yaw, d_pitch = delta("yaw"), delta("pitch")
    offsets = [br.gaze_offset_deg(r, base) for r in rows]  # (가로°, 세로°) 머리+눈 결합 시선
    turn = [d is not None and abs(d) >= br.HEAD_TURN_DEG for d in d_yaw]
    # pitch 는 고개를 숙이면 + (p02 실측: +13° 숙여 턱 괴기, −11° 정면보다 듦)
    down = [d is not None and d >= br.HEAD_DOWN_DEG for d in d_pitch]
    # 머리+눈 결합 시선이 기준에서 가로·세로로 벗어남. 고개를 돌리거나 숙인 프레임은 그 행동 쪽이고,
    # 손이 얼굴 근처에 있거나 가린 프레임은 눈 랜드마크가 흔들려(p02 31~46초) 판정하지 않는다
    hand_on = [bool(r.get("near")) or bool(r.get("occlusion")) for r in rows]
    gaze_off = [((h is not None and abs(h) >= br.GAZE_OFF_H_DEG) or (v is not None and abs(v) >= br.GAZE_OFF_V_DEG))
                and not tu and not dn and not ho for (h, v), tu, dn, ho in zip(offsets, turn, down, hand_on)]
    hair = [bool(r.get("hair")) for r in rows]
    # 안경을 만지는 손가락도 얼굴 상자 안이라 프레임 단위 near 는 함께 켜진다.
    # 1초 이상 이어진 hand_near_face 구간 안의 프레임만 그쪽 행동으로 보고 뺀다.
    near_segs = br.to_segments(t, [bool(r.get("near")) for r in rows], frame_s)
    in_near = [any(s.start_s <= tt < s.end_s for s in near_segs) for tt in t]
    glasses = [bool(r.get("glasses")) and not n for r, n in zip(rows, in_near)]
    smile = [(r.get("smile") or 0) >= br.SMILE_SCORE for r in rows]

    fws = [w for w in get("fw") if w]
    fw = statistics.median(fws) if fws else None
    sway_x = [None if (c is None or not fw) else c / fw for c in get("cx")]  # 얼굴 폭 단위

    segs = {
        "head_shake": br.oscillation_segments(t, get("yaw"), br.SHAKE_WINDOW_S, br.SHAKE_CHANGES,
                                              br.SHAKE_RANGE_DEG, br.SHAKE_DEADBAND_DEG),
        "body_sway": br.oscillation_segments(t, sway_x, br.SWAY_WINDOW_S, br.SWAY_CHANGES,
                                             br.SWAY_RANGE, br.SWAY_DEADBAND),
        "head_turn": br.to_segments(t, turn, frame_s, min_s=br.HEAD_TURN_MIN_S),
        "head_down": br.to_segments(t, down, frame_s, min_s=br.HEAD_DOWN_MIN_S),
        "gaze_away": br.to_segments(t, gaze_off, frame_s, min_s=br.GAZE_OFF_MIN_S),
        "hair_touch": br.to_segments(t, hair, frame_s, min_s=0.5),
        "glasses_touch": br.drop_near(br.short_events(t, glasses, frame_s), t,
                                      [bool(r.get("occlusion")) for r in rows], br.OCCLUSION_GUARD_S),
        "smile": br.to_segments(t, smile, frame_s, min_s=0.5),
    }
    face_frames = sum(r["face"] for r in rows) or 1
    minutes = (t[-1] - t[0]) / 60 if len(t) > 1 else 1
    summary = {
        "baseline": {k: (round(v, 3) if v is not None else None) for k, v in base.items()},
        "smile_ratio": round(sum(smile) / face_frames, 3),
        "brow_down_ratio": round(sum(r.get("brow_down") is not None and base["brow_down"] is not None
                                     and r["brow_down"] - base["brow_down"] >= br.BROW_DOWN_DELTA
                                     for r in rows) / face_frames, 3),  # 참고값
        "gaze_away_per_min": round(len(segs["gaze_away"]) / minutes, 2),
        "gaze_shift_per_min": round(br.count_transitions(gaze_off) / minutes, 2),  # 짧은 이동 포함(참고값)
        "glasses_per_5min": round(len(segs["glasses_touch"]) / minutes * 5, 2),
        "distributions": {"d_yaw": dist(d_yaw), "d_pitch": dist(d_pitch),
                          "gaze_h_deg": dist([h for h, _ in offsets]), "gaze_v_deg": dist([v for _, v in offsets]),
                          "smile": dist(get("smile")), "brow_down": dist(get("brow_down"))},
    }
    def in_segs(ss):
        return [any(s.start_s <= tt <= s.end_s for s in ss) for tt in t]

    summary["head_shake_per_min"] = round(len(segs["head_shake"]) / minutes, 2)
    summary["body_sway_per_min"] = round(len(segs["body_sway"]) / minutes, 2)
    summary["distributions"]["sway_x"] = dist(sway_x)
    flags = {"head_shake": in_segs(segs["head_shake"]), "body_sway": in_segs(segs["body_sway"]),
             "head_turn": turn, "head_down": down, "gaze_away": gaze_off, "hair_touch": hair,
             "glasses_touch": glasses, "smile": smile}
    return segs, summary, flags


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
