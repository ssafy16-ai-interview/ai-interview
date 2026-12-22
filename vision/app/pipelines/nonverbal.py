"""AI-02 비언어 행동: 프레임 값(row) 목록 → 본인 기준값, 행동별 구간, 요약.

규칙 숫자는 app/detectors/rules.py 에 있다. 평가 기준: docs/spec/evaluation-criteria.md C-1·C-3.
"""

from __future__ import annotations

import statistics

from app.detectors import rules as br


def dist(values) -> dict | None:
    vals = [v for v in values if v is not None]
    if not vals:
        return None
    if len(vals) >= 20:
        q = statistics.quantiles(vals, n=20)
    elif len(vals) >= 2:  # 표본이 적으면 양 끝을 포함하는 방식(전에는 p95 가 최솟값이 됐다)
        q = statistics.quantiles(vals, n=20, method="inclusive")
    else:
        q = [vals[0]] * 19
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
    gaze_far = [(h is not None and abs(h) >= br.GAZE_OFF_H_DEG) or (v is not None and abs(v) >= br.GAZE_OFF_V_DEG)
                for h, v in offsets]
    gaze_off = [f and not tu and not dn and not ho for f, tu, dn, ho in zip(gaze_far, turn, down, hand_on)]
    hair = [bool(r.get("hair")) for r in rows]
    # 안경을 만지는 손가락도 얼굴 상자 안이라 프레임 단위 near 는 함께 켜진다.
    # GLASSES_NEAR_S(1초) 이상 이어진 near 구간 안의 프레임만 얼굴 쪽 손으로 보고 뺀다.
    near_segs = br.to_segments(t, [bool(r.get("near")) for r in rows], frame_s, min_s=br.GLASSES_NEAR_S)
    in_near = [any(s.start_s <= tt < s.end_s for s in near_segs) for tt in t]
    glasses = [bool(r.get("glasses")) and not n for r, n in zip(rows, in_near)]
    smile = [(r.get("smile") or 0) >= br.SMILE_SCORE for r in rows]

    fws = [w for w in get("fw") if w]
    fw = statistics.median(fws) if fws else None
    sway_x = [None if (c is None or not fw) else c / fw for c in get("cx")]  # 얼굴 폭 단위

    segs = {
        "hand_near_face": br.to_segments(t, [bool(r.get("near")) for r in rows], frame_s,
                                          min_s=br.MIN_DURATION_S),
        # 얼굴이 한 프레임보다 길게 끊기면 그 앞뒤 움직임을 이어 세지 않는다
        "head_shake": br.oscillation_segments(t, get("yaw"), br.SHAKE_WINDOW_S, br.SHAKE_CHANGES,
                                              br.SHAKE_RANGE_DEG, br.SHAKE_DEADBAND_DEG, max_gap_s=frame_s * 1.5),
        "body_sway": br.oscillation_segments(t, sway_x, br.SWAY_WINDOW_S, br.SWAY_CHANGES,
                                             br.SWAY_RANGE, br.SWAY_DEADBAND, max_gap_s=frame_s * 1.5),
        "head_turn": br.to_segments(t, turn, frame_s, min_s=br.HEAD_TURN_MIN_S),
        "head_down": br.to_segments(t, down, frame_s, min_s=br.HEAD_DOWN_MIN_S),
        "gaze_away": br.to_segments(t, gaze_off, frame_s, min_s=br.GAZE_OFF_MIN_S),
        "hair_touch": br.to_segments(t, hair, frame_s, min_s=br.HAIR_TOUCH_MIN_S),
        "glasses_touch": br.drop_near(br.short_events(t, glasses, frame_s), t,
                                      [bool(r.get("occlusion")) for r in rows], br.OCCLUSION_GUARD_S),
        "smile": br.to_segments(t, smile, frame_s, min_s=br.SMILE_MIN_S),
    }
    # 1초 미만의 손 구간이 안경 만지기와 겹치면 안경 만지기로만 센다(한 동작을 두 번 세지 않는다)
    segs["hand_near_face"] = [s for s in segs["hand_near_face"]
                              if s.duration_s + 1e-9 >= br.GLASSES_NEAR_S
                              or not any(g.start_s < s.end_s and s.start_s < g.end_s for g in segs["glasses_touch"])]
    face_frames = sum(r["face"] for r in rows) or 1
    minutes = max(t[-1] - t[0], frame_s) / 60 if len(t) > 1 else 1  # 시각이 모두 같아도 0 으로 나누지 않는다
    summary = {
        "baseline": {k: (round(v, 3) if v is not None else None) for k, v in base.items()},
        "smile_ratio": round(sum(smile) / face_frames, 3),
        "brow_down_ratio": round(sum(r.get("brow_down") is not None and base["brow_down"] is not None
                                     and r["brow_down"] - base["brow_down"] >= br.BROW_DOWN_DELTA
                                     for r in rows) / face_frames, 3),  # 참고값
        "gaze_away_per_min": round(len(segs["gaze_away"]) / minutes, 2),
        "gaze_shift_per_min": round(br.count_transitions(gaze_off) / minutes, 2),  # 짧은 이동 포함(참고값)
        # 진단용: 시선을 놓쳤을 때 각도가 모자랐는지, 시간이 짧았는지, 고개·손 프레임으로 빠졌는지 가린다(11차)
        "gaze_off_longest_s": round(max((s.duration_s for s in br.to_segments(t, gaze_off, frame_s, min_s=0)),
                                        default=0.0), 2),
        "gaze_far_excluded_frames": sum(f and not g for f, g in zip(gaze_far, gaze_off)),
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


def observe(rows: list[dict], baseline_s: float = 3.0, frame_s: float = 0.1) -> dict:
    """서비스 진입점: 프레임 값 목록 → ObservationBatch 의 events·quality 와 요약.

    baseline_s: 촬영 초반 본인 기준값을 잡는 시간(C-1 캘리브레이션). frame_s: 프레임 간격(10fps = 0.1).
    """
    from app.schemas.observation import build_events, build_quality

    if not rows:
        return {"events": [], "quality": [], "summary": {}}
    segs, summary, _ = behaviors(rows, baseline_s, frame_s)
    base = summary["baseline"]
    quality = build_quality(rows, frame_s, base, list(segs))
    valid = {q["metric_key"]: q["valid_intervals"] for q in quality}
    return {"events": build_events(rows, segs, base, valid), "quality": quality, "summary": summary}
