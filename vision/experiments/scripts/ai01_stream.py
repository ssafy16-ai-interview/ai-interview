"""AI-01: 녹화 중 실시간 처리 경로(640px JPEG 10fps 수신)에서 녹화가 끝난 뒤 남는 비전 처리 시간을 잰다.

서비스 경로(노션 10): 브라우저가 640px JPEG 를 10fps 로 보내고, vision 이 받는 대로 처리한다.
- 프레임마다 서버 쪽 비용(JPEG 디코드 + 얼굴 추론 + 손 추론(N 프레임마다))을 실제로 잰다.
- 그 비용으로 "한 줄 대기열"을 계산한다: 도착 a_i = i × 100ms, 끝 f_i = max(a_i, f_(i-1)) + p_i.
  처리 시간이 도착 간격과 무관하다고 보면 실제로 5분을 기다리지 않아도 같은 결과가 나온다.
- 결과: 녹화 종료(마지막 프레임 도착) 뒤 남는 시간, 최대 밀림, 실시간 대비 배수.

사용 예:
    python ai01_stream.py <5분 영상> --out <저장소 밖 json> [--hand-every 2] [--quality 80]
"""

from __future__ import annotations

import argparse
import json
import statistics
import sys
import time
from pathlib import Path

import cv2
import mediapipe as mp
import numpy as np

from ai01_timing import create_landmarkers, resize_long_side


def queue_backlog(arrivals_s: list[float], costs_s: list[float]) -> dict:
    """한 줄 대기열. 반환: 마지막 도착 뒤 남는 시간, 최대 밀림(끝 − 도착)."""
    finish = 0.0
    max_lag = 0.0
    for a, p in zip(arrivals_s, costs_s):
        finish = max(a, finish) + p
        max_lag = max(max_lag, finish - a)
    return {"tail_after_last_frame_s": round(finish - arrivals_s[-1], 3) if arrivals_s else 0.0,
            "max_lag_s": round(max_lag, 3)}


def measure(video: Path, fps: float, long_side: int, hand_every: int, quality: int) -> dict:
    cap = cv2.VideoCapture(str(video))
    if not cap.isOpened():
        sys.exit(f"영상을 열 수 없음: {video.name}")
    face_lm, hand_lm = create_landmarkers(face_extras=True)
    interval_ms, next_ms, n = 1000.0 / fps, 0.0, 0
    costs, sizes = [], []
    while True:
        ok, frame = cap.read()
        if not ok:
            break
        pos = cap.get(cv2.CAP_PROP_POS_MSEC)
        if pos + 1e-6 < next_ms:
            continue
        next_ms += interval_ms
        # 브라우저 쪽 일(크기 줄이기, JPEG 인코딩)은 서버 비용에 넣지 않는다
        ok, jpg = cv2.imencode(".jpg", resize_long_side(frame, long_side), [cv2.IMWRITE_JPEG_QUALITY, quality])
        if not ok:
            continue
        payload = jpg.tobytes()
        sizes.append(len(payload))
        t0 = time.perf_counter()
        img = cv2.imdecode(np.frombuffer(payload, np.uint8), cv2.IMREAD_COLOR)
        if img is None:
            sys.exit(f"JPEG 디코드 실패: 프레임 {n}")
        rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
        image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
        ts = int(n * interval_ms)
        face_lm.detect_for_video(image, ts)
        if n % hand_every == 0:
            hand_lm.detect_for_video(image, ts)
        costs.append(time.perf_counter() - t0)
        n += 1
    cap.release()
    face_lm.close()
    hand_lm.close()
    arrivals = [i * interval_ms / 1000.0 for i in range(len(costs))]
    duration = len(costs) * interval_ms / 1000.0
    ms = sorted(c * 1000 for c in costs)
    return {
        "video": video.name, "frames": len(costs), "duration_s": round(duration, 1),
        "fps": fps, "long_side": long_side, "hand_every": hand_every, "jpeg_quality": quality,
        "jpeg_kb_mean": round(statistics.mean(sizes) / 1024, 1) if sizes else None,
        "upload_kbps_mean": round(statistics.mean(sizes) * 8 * fps / 1000, 1) if sizes else None,
        "server_cost_total_s": round(sum(costs), 1),
        "realtime_factor": round(sum(costs) / duration, 3) if duration else None,
        "cost_ms_p50": round(ms[len(ms) // 2], 1) if ms else None,
        "cost_ms_p95": round(ms[int(len(ms) * 0.95)], 1) if ms else None,
        **queue_backlog(arrivals, costs),
    }


def main() -> int:
    ap = argparse.ArgumentParser(description="실시간 JPEG 수신 경로의 녹화 후 잔여 처리 시간")
    ap.add_argument("video", type=Path)
    ap.add_argument("--fps", type=float, default=10.0)
    ap.add_argument("--long-side", type=int, default=640)
    ap.add_argument("--hand-every", type=int, default=2)
    ap.add_argument("--quality", type=int, default=80)
    ap.add_argument("--out", type=Path, required=True)
    args = ap.parse_args()
    report = measure(args.video, args.fps, args.long_side, args.hand_every, args.quality)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
