import sys
import unittest
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import mpii_gaze_eval as mg  # noqa: E402


class TrueAnglesTest(unittest.TestCase):
    def test_looking_at_camera_is_zero(self):
        fc = np.array([30.0, -20.0, 500.0])  # 얼굴: 카메라 앞 50cm, 약간 옆·위
        h, v = mg.true_angles(fc, np.array([0.0, 0.0, 0.0]))  # 카메라(원점)를 봄
        self.assertAlmostEqual(h, 0.0, places=6)
        self.assertAlmostEqual(v, 0.0, places=6)

    def test_screen_below_camera_is_down(self):
        fc = np.array([0.0, 0.0, 500.0])
        h, v = mg.true_angles(fc, np.array([0.0, 150.0, 0.0]))  # 카메라 15cm 아래 화면
        self.assertAlmostEqual(h, 0.0, places=6)
        self.assertAlmostEqual(v, np.degrees(np.arctan2(150, 500)), places=6)
        self.assertGreater(v, 0)

    def test_right_is_positive(self):
        h, _ = mg.true_angles(np.array([0.0, 0.0, 500.0]), np.array([100.0, 0.0, 0.0]))
        self.assertGreater(h, 0)


if __name__ == "__main__":
    unittest.main()
