"""MediaPipe 실시간 추론: JPEG 한 장 → frame_row 한 줄. 스트림(연결)마다 하나 만든다(VIDEO 모드는 시각이 늘어나야 한다).

설정은 AI-01 7차 측정과 같다: 얼굴은 매 프레임(표정 수치·자세 행렬 포함), 손은 2프레임마다(10fps → 5fps).
"""

from __future__ import annotations

from collections import deque
from collections.abc import Iterable, Iterator
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import cv2
import numpy as np

from app.detectors.frame import frame_row
from app.service.session import FrameError

FACE_MODEL = "face_landmarker.task"
HAND_MODEL = "hand_landmarker.task"
# 브라우저가 알려 준 rotation_deg 만큼 시계 방향으로 돌려 바로 세운다 [제안: 승규와 방향 확인]
_ROTATE = {90: cv2.ROTATE_90_CLOCKWISE, 180: cv2.ROTATE_180, 270: cv2.ROTATE_90_COUNTERCLOCKWISE}
RECORDED_LOOKAHEAD = 8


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
        image, ts, aspect = self._prepare_image(img, rotation_deg, capture_ms)
        face = self._face.detect_for_video(image, ts)
        if self._n % self._hand_every == 0:
            self._hands = self._detect_hands(image, ts)
        self._n += 1
        return self._row(capture_ms, aspect, face, self._hands)

    def analyze_recording_images(self, frames: Iterable[tuple[np.ndarray, int, int]]) -> Iterator[dict]:
        # Each graph sees frames in timestamp order. Queue a few hand frames ahead
        # to overlap full hand detection with video decode and face tracking.
        pending = deque()
        with ThreadPoolExecutor(max_workers=1) as worker:
            for img, rotation_deg, capture_ms in frames:
                image, ts, aspect = self._prepare_image(img, rotation_deg, capture_ms)
                hand = worker.submit(self._detect_hands, image, ts) if self._n % self._hand_every == 0 else None
                self._n += 1
                pending.append((image, ts, capture_ms, aspect, hand))
                if len(pending) >= RECORDED_LOOKAHEAD:
                    yield self._recorded_row(pending.popleft())
            while pending:
                yield self._recorded_row(pending.popleft())

    def _recorded_row(self, item) -> dict:
        image, ts, capture_ms, aspect, hand = item
        face = self._face.detect_for_video(image, ts)
        if hand is not None:
            self._hands = hand.result()
        return self._row(capture_ms, aspect, face, self._hands)

    def _prepare_image(self, img: np.ndarray, rotation_deg: int, capture_ms: int):
        if rotation_deg in _ROTATE:
            img = cv2.rotate(img, _ROTATE[rotation_deg])
        rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)
        image = self._mp.Image(image_format=self._mp.ImageFormat.SRGB, data=rgb)
        ts = max(capture_ms, self._last_ts + 1)
        self._last_ts = ts
        return image, ts, rgb.shape[1] / rgb.shape[0]

    def _detect_hands(self, image, ts: int) -> list:
        hand = self._hand.detect_for_video(image, ts)
        return [[(p.x, p.y) for p in h] for h in hand.hand_landmarks]

    @staticmethod
    def _row(capture_ms: int, aspect: float, fr, hands: list) -> dict:
        face = [(p.x, p.y) for p in fr.face_landmarks[0]] if fr.face_landmarks else None
        matrix = fr.facial_transformation_matrixes[0] if fr.facial_transformation_matrixes else None
        blends = {c.category_name: c.score for c in fr.face_blendshapes[0]} if fr.face_blendshapes else None
        return frame_row(capture_ms / 1000.0, face, hands, aspect, matrix, blends)

    def close(self) -> None:
        self._face.close()
        self._hand.close()
