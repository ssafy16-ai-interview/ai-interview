"""MediaPipe 실시간 추론: JPEG 한 장 → frame_row 한 줄. 스트림(연결)마다 하나 만든다(VIDEO 모드는 시각이 늘어나야 한다).

설정은 AI-01 7차 측정과 같다: 얼굴은 매 프레임(표정 수치·자세 행렬 포함), 손은 2프레임마다(10fps → 5fps).
"""

from __future__ import annotations

from pathlib import Path

import cv2
import numpy as np

from app.detectors.frame import frame_row
from app.service.session import FrameError

FACE_MODEL = "face_landmarker.task"
HAND_MODEL = "hand_landmarker.task"
# 브라우저가 알려 준 rotation_deg 만큼 시계 방향으로 돌려 바로 세운다 [제안: 승규와 방향 확인]
_ROTATE = {90: cv2.ROTATE_90_CLOCKWISE, 180: cv2.ROTATE_180, 270: cv2.ROTATE_90_COUNTERCLOCKWISE}


def models_present(model_dir: Path) -> bool:
    return all((model_dir / name).exists() for name in (FACE_MODEL, HAND_MODEL))


class MediaPipeAnalyzer:
    def __init__(self, model_dir: Path, hand_every: int = 2):
        import mediapipe as mp
        from mediapipe.tasks.python import BaseOptions, vision

        self._mp = mp
        self._face = vision.FaceLandmarker.create_from_options(vision.FaceLandmarkerOptions(
            base_options=BaseOptions(model_asset_path=str(model_dir / FACE_MODEL)),
            running_mode=vision.RunningMode.VIDEO, num_faces=1,
            output_face_blendshapes=True, output_facial_transformation_matrixes=True))
        self._hand = vision.HandLandmarker.create_from_options(vision.HandLandmarkerOptions(
            base_options=BaseOptions(model_asset_path=str(model_dir / HAND_MODEL)),
            running_mode=vision.RunningMode.VIDEO, num_hands=2))
        self._hand_every = hand_every
        self._n = 0
        self._hands: list = []  # 손을 안 돌린 프레임은 직전 손 결과를 쓴다
        self._last_ts = -1

    def __call__(self, jpeg: bytes, rotation_deg: int, capture_ms: int) -> dict:
        img = cv2.imdecode(np.frombuffer(jpeg, np.uint8), cv2.IMREAD_COLOR)
        if img is None:
            raise FrameError("BAD_JPEG", "JPEG 를 풀 수 없다")
        return self.analyze_image(img, rotation_deg, capture_ms)

    def analyze_image(self, img: np.ndarray, rotation_deg: int, capture_ms: int) -> dict:
        if rotation_deg in _ROTATE:
            img = cv2.rotate(img, _ROTATE[rotation_deg])
        rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
        image = self._mp.Image(image_format=self._mp.ImageFormat.SRGB, data=rgb)
        ts = max(capture_ms, self._last_ts + 1)
        self._last_ts = ts
        fr = self._face.detect_for_video(image, ts)
        if self._n % self._hand_every == 0:
            self._hands = [[(p.x, p.y) for p in h] for h in self._hand.detect_for_video(image, ts).hand_landmarks]
        self._n += 1
        face = [(p.x, p.y) for p in fr.face_landmarks[0]] if fr.face_landmarks else None
        matrix = fr.facial_transformation_matrixes[0] if fr.facial_transformation_matrixes else None
        blends = {c.category_name: c.score for c in fr.face_blendshapes[0]} if fr.face_blendshapes else None
        return frame_row(capture_ms / 1000.0, face, self._hands, rgb.shape[1] / rgb.shape[0], matrix, blends)

    def close(self) -> None:
        self._face.close()
        self._hand.close()
