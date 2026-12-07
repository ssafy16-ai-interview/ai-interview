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

# 2026-12-04 에 받은 파일의 sha256. 배포 이미지가 같은 모델을 쓰는지, 받는 중 바뀌지 않았는지 확인한다
SHA256 = {
    "face_landmarker.task": "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff",
    "hand_landmarker.task": "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1",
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
            if sha256(dest) != SHA256[name]:
                print(f"해시 다름  {name}: 지우고 다시 받는다", file=sys.stderr)
                dest.unlink()
            else:
                print(f"있음  {name}  {dest.stat().st_size:,} bytes")
                continue
        tmp = dest.with_suffix(".part")
        urllib.request.urlretrieve(url, tmp)
        if sha256(tmp) != SHA256[name]:
            tmp.unlink()
            print(f"해시 불일치  {name}: 모델이 바뀌었거나 받는 중 손상됐다. SHA256 값을 확인한 뒤 고친다", file=sys.stderr)
            return 1
        tmp.replace(dest)
        print(f"받음  {name}  {dest.stat().st_size:,} bytes  sha256 확인")
    return 0


if __name__ == "__main__":
    sys.exit(main())
