import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import behavior_rules as br  # noqa: E402


def make_face():
    """0.4~0.6 정사각형 얼굴. 필요한 랜드마크 번호에만 의미 있는 좌표를 둔다."""
    face = [(0.5, 0.5)] * 478
    face[10], face[152] = (0.4, 0.4), (0.6, 0.6)  # 상자 모서리 (이마 위, 턱 끝)
    face[br.NOSE_BRIDGE] = (0.5, 0.45)
    face[br.NOSE_TIP] = (0.5, 0.5)
    face[br.LOWER_LIP] = (0.5, 0.56)
    face[br.MOUTH_LEFT], face[br.MOUTH_RIGHT] = (0.46, 0.54), (0.54, 0.54)
    return face


def hand_at(x, y, n_inside, spread=0.01):
    """관절 n_inside 개는 (x, y) 근처, 나머지는 화면 아래쪽 멀리."""
    pts = [(x + i * 0.001, y) for i in range(n_inside)]
    pts += [(0.5 + i * spread * 0.1, 0.95) for i in range(21 - n_inside)]
    return pts


class HandFaceStateTest(unittest.TestCase):
    def test_chin_rest_is_near(self):
        s = br.hand_face_state(make_face(), [hand_at(0.5, 0.59, 5)])
        self.assertTrue(s["near"])
        self.assertEqual(s["region"], "chin_cheek")

    def test_two_points_is_not_near(self):
        self.assertFalse(br.hand_face_state(make_face(), [hand_at(0.5, 0.59, 2)])["near"])

    def test_margin_counts_just_outside_face(self):
        # 얼굴 폭 0.2 의 10% = 0.02 → 0.615 는 상자(0.62) 안
        self.assertTrue(br.hand_face_state(make_face(), [hand_at(0.5, 0.615, 4)])["near"])

    def test_mouth_region(self):
        self.assertEqual(br.hand_face_state(make_face(), [hand_at(0.49, 0.53, 6)])["region"], "mouth")

    def test_big_hand_is_occlusion_not_near(self):
        big = [(0.2 + i * 0.03, 0.5) for i in range(21)]  # 폭 0.6 ≥ 얼굴 0.2 × 1.5
        s = br.hand_face_state(make_face(), [big])
        self.assertTrue(s["occlusion"])
        self.assertFalse(s["near"])

    def test_no_face(self):
        self.assertFalse(br.hand_face_state(None, [hand_at(0.5, 0.5, 21)])["near"])


class SegmentTest(unittest.TestCase):
    def test_merge_small_gap_and_drop_short(self):
        times = [i / 10 for i in range(40)]
        flags = [False] * 40
        for i in list(range(5, 12)) + list(range(15, 20)):  # 0.3초 틈 → 이어짐
            flags[i] = True
        flags[30] = flags[31] = True  # 0.2초 → 버림
        segs = br.to_segments(times, flags, 0.1)
        self.assertEqual(len(segs), 1)
        self.assertAlmostEqual(segs[0].start_s, 0.5)
        self.assertAlmostEqual(segs[0].end_s, 2.0)

    def test_big_gap_splits(self):
        times = [i / 10 for i in range(40)]
        flags = [5 <= i < 16 or 22 <= i < 35 for i in range(40)]  # 틈 0.6초
        self.assertEqual(len(br.to_segments(times, flags, 0.1)), 2)

    def test_length_mismatch(self):
        with self.assertRaises(ValueError):
            br.to_segments([0.0], [True, False], 0.1)


class ReviewStatusTest(unittest.TestCase):
    def test_statuses(self):
        from ai02_review import review_status
        self.assertEqual(review_status(True, ["yes", "yes"]), "agree")
        self.assertEqual(review_status(True, ["no", "no"]), "rule_mismatch")
        self.assertEqual(review_status(False, ["yes", "no"]), "disagree")
        self.assertEqual(review_status(False, ["unsure", "unsure"]), "disagree")
        self.assertEqual(review_status(False, ["error", "no"]), "disagree")


if __name__ == "__main__":
    unittest.main()
