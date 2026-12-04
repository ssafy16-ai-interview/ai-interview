"""AI-01: 영상 1개를 설계 조건으로 처리할 때 걸리는 시간을 잰다.

설계 조건(노션 08 7절): 분석 프레임은 긴 변 640px, 목표 10fps.
얼굴(Face Landmarker)과 손(Hand Landmarker, 관절 전부)을 VIDEO 모드로 돌리고
디코딩·리사이즈 시간과 모델별 추론 시간을 따로 잰다.

사용 예 (저장소 루트에서):
    vision/.venv/Scripts/python vision/experiments/scripts/ai01_timing.py <영상 경로> --fps 10

결과 JSON은 vision/experiments/results/ 에 저장한다(Git 제외).
영상 자체는 저장소 밖에 둔다.
"""

from __future__ import annotations

import argparse
import json
import os
import platform
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

import cv2
import mediapipe as mp
from mediapipe.tasks import python as mp_tasks
from mediapipe.tasks.python import vision

from timing_stats import StageTimes, project_seconds

VISION_DIR = Path(__file__).resolve().parents[2]
MODEL_DIR = VISION_DIR / "models"
RESULT_DIR = VISION_DIR / "experiments" / "results"


def resize_long_side(frame, long_side: int):
    h, w = frame.shape[:2]
    scale = long_side / max(h, w)
    if scale >= 1:
        return frame
    return cv2.resize(frame, (round(w * scale), round(h * scale)), interpolation=cv2.INTER_AREA)


def create_landmarkers():
    for name in ("face_landmarker.task", "hand_landmarker.task"):
        if not (MODEL_DIR / name).exists():
            sys.exit(f"모델 없음: {MODEL_DIR / name} → download_models.py 를 먼저 실행")
    face = vision.FaceLandmarker.create_from_options(
        vision.FaceLandmarkerOptions(
            base_options=mp_tasks.BaseOptions(model_asset_path=str(MODEL_DIR / "face_landmarker.task")),
            running_mode=vision.RunningMode.VIDEO,
            num_faces=1,
        )
    )
    hand = vision.HandLandmarker.create_from_options(
        vision.HandLandmarkerOptions(
            base_options=mp_tasks.BaseOptions(model_asset_path=str(MODEL_DIR / "hand_landmarker.task")),
            running_mode=vision.RunningMode.VIDEO,
            num_hands=2,
        )
    )
    return face, hand


def measure(video_path: Path, target_fps: float, long_side: int) -> dict:
    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        sys.exit(f"영상을 열 수 없음: {video_path.name}")
    source_fps = cap.get(cv2.CAP_PROP_FPS) or 0.0
    source_size = (int(cap.get(cv2.CAP_PROP_FRAME_WIDTH)), int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT)))

    face, hand = create_landmarkers()
    decode, face_t, hand_t = StageTimes(), StageTimes(), StageTimes()
    interval_ms = 1000.0 / target_fps
    next_sample_ms = 0.0
    last_ts_ms = -1
    frames_read = sampled = face_found = hands_found = 0
    video_ms = 0.0

    wall_start = time.perf_counter()
    while True:
        t0 = time.perf_counter()
        ok, frame = cap.read()
        if not ok:
            break
        frames_read += 1
        pos_ms = cap.get(cv2.CAP_PROP_POS_MSEC)
        video_ms = max(video_ms, pos_ms)
        if pos_ms + 1e-6 < next_sample_ms:
            decode.add(time.perf_counter() - t0)  # 버리는 프레임도 디코딩 비용은 든다
            continue
        next_sample_ms += interval_ms
        rgb = cv2.cvtColor(resize_long_side(frame, long_side), cv2.COLOR_BGR2RGB)
        image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb)
        decode.add(time.perf_counter() - t0)

        ts_ms = max(int(pos_ms), last_ts_ms + 1)  # VIDEO 모드는 단조 증가 타임스탬프가 필요하다
        last_ts_ms = ts_ms

        t1 = time.perf_counter()
        face_result = face.detect_for_video(image, ts_ms)
        face_t.add(time.perf_counter() - t1)

        t2 = time.perf_counter()
        hand_result = hand.detect_for_video(image, ts_ms)
        hand_t.add(time.perf_counter() - t2)

        sampled += 1
        face_found += bool(face_result.face_landmarks)
        hands_found += bool(hand_result.hand_landmarks)
    wall_s = time.perf_counter() - wall_start
    cap.release()
    face.close()
    hand.close()

    video_s = video_ms / 1000.0
    return {
        "measured_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "input": {
            "file": video_path.name,
            "duration_s": round(video_s, 2),
            "source_fps": round(source_fps, 2),
            "source_size": source_size,
            "frames_read": frames_read,
        },
        "settings": {"target_fps": target_fps, "long_side_px": long_side, "running_mode": "VIDEO",
                     "num_faces": 1, "num_hands": 2},
        "result": {
            "wall_s": round(wall_s, 2),
            "realtime_factor": round(wall_s / video_s, 3) if video_s else None,
            "projected_300s_video_s": project_seconds(wall_s, video_s),
            "frames_analyzed": sampled,
            "effective_fps": round(sampled / video_s, 2) if video_s else None,
            "face_detected_ratio": round(face_found / sampled, 3) if sampled else None,
            "hands_detected_ratio": round(hands_found / sampled, 3) if sampled else None,
        },
        "stages": {"decode_resize": decode.summary(), "face": face_t.summary(), "hand": hand_t.summary()},
        "environment": {
            "platform": platform.platform(),
            "processor": platform.processor(),
            "cpu_count": os.cpu_count(),
            "python": platform.python_version(),
            "mediapipe": mp.__version__,
            "opencv": cv2.__version__,
            "delegate": "CPU",
        },
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="AI-01 영상 분석 시간 측정")
    parser.add_argument("video", type=Path)
    parser.add_argument("--fps", type=float, default=10.0, help="분석 프레임 수/초 (설계 목표 10)")
    parser.add_argument("--long-side", type=int, default=640, help="긴 변 픽셀 (설계 640)")
    args = parser.parse_args()
    if args.fps <= 0:
        parser.error("--fps 는 0보다 커야 한다")
    if not args.video.is_file():
        parser.error(f"파일 없음: {args.video}")

    report = measure(args.video, args.fps, args.long_side)
    RESULT_DIR.mkdir(parents=True, exist_ok=True)
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    out = RESULT_DIR / f"{args.video.stem}-{args.fps:g}fps-{stamp}.json"
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    r = report["result"]
    print(f"영상 {report['input']['duration_s']}초 → 처리 {r['wall_s']}초 "
          f"(실시간 대비 {r['realtime_factor']}배, 5분 환산 {r['projected_300s_video_s']}초 추정)")
    print(f"분석 프레임 {r['frames_analyzed']}개, 얼굴 검출 {r['face_detected_ratio']}, 손 검출 {r['hands_detected_ratio']}")
    for name, s in report["stages"].items():
        print(f"  {name:13s} 합계 {s['total_s']}초  p50 {s['p50_ms']}ms  p95 {s['p95_ms']}ms")
    print(f"결과: {out.relative_to(VISION_DIR.parent)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
