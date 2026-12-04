"""AI-01에 쓰는 MediaPipe 모델 파일을 vision/models/ 로 받는다.

주소는 MediaPipe 공식 가이드(developers.google.com/edge/mediapipe/solutions/vision/
face_landmarker, hand_landmarker)의 모델 링크에서 확인했다(2026-12-04).
모델 파일은 Git에 넣지 않는다(.gitignore).
"""

import hashlib
import sys
import urllib.request
from pathlib import Path

MODELS = {
    "face_landmarker.task": "https://huggingface.co/litert-community/MediaPipe-FaceLandmarker/resolve/main/face_landmarker.task",
    "hand_landmarker.task": "https://huggingface.co/litert-community/MediaPipe-HandLandmarker-Full/resolve/main/hand_landmarker.task",
}

MODEL_DIR = Path(__file__).resolve().parents[2] / "models"


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    MODEL_DIR.mkdir(parents=True, exist_ok=True)
    for name, url in MODELS.items():
        dest = MODEL_DIR / name
        if dest.exists():
            print(f"있음  {name}  {dest.stat().st_size:,} bytes  sha256={sha256(dest)[:16]}")
            continue
        tmp = dest.with_suffix(".part")
        urllib.request.urlretrieve(url, tmp)
        tmp.replace(dest)
        print(f"받음  {name}  {dest.stat().st_size:,} bytes  sha256={sha256(dest)[:16]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
