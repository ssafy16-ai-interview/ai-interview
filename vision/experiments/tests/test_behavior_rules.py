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


def make_hand(placed: dict[int, tuple[float, float]], palm: float = 0.08):
    """관절 21개. placed 에 준 번호만 그 위치에 두고, 나머지는 화면 아래(얼굴 밖)에 둔다.

    손목(0)~가운데 손가락 뿌리(9) 길이 = palm. 얼굴 높이 0.2 기준 palm 0.08 → 비율 0.4(얼굴에 댄 손).
    """
    pts = [(0.3, 0.95)] * 21
    pts[br.WRIST], pts[br.MIDDLE_MCP] = (0.3, 0.95), (0.3, 0.95 - palm)
    for i, p in placed.items():
        pts[i] = p
    return pts


def hand_at(x, y, n_inside):
    """손가락 끝이 아닌 관절 n_inside 개를 (x, y) 근처에 둔다."""
    idx = [i for i in range(1, 21) if i not in br.FINGERTIPS and i != br.MIDDLE_MCP][:n_inside]
    return make_hand({i: (x + k * 0.001, y) for k, i in enumerate(idx)})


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

    def test_region_follows_fingertips_not_palm(self):
        # v0 오류 재현: 손가락 끝 2개는 눈, 손바닥 관절 4개는 뺨 → 눈·이마
        placed = {4: (0.47, 0.44), 8: (0.48, 0.45), 1: (0.45, 0.58), 2: (0.45, 0.59), 3: (0.46, 0.59), 5: (0.46, 0.6)}
        s = br.hand_face_state(make_face(), [make_hand(placed)])
        self.assertTrue(s["near"])
        self.assertEqual(s["region"], "eyes_forehead")

    def test_big_palm_is_occlusion_not_near(self):
        # 손바닥 0.16 / 얼굴 높이 0.2 = 0.8 ≥ 0.70 → 카메라 앞 가림
        hand = make_hand({i: (0.45 + i * 0.005, 0.5) for i in (1, 2, 3, 5, 6)}, palm=0.16)
        s = br.hand_face_state(make_face(), [hand])
        self.assertTrue(s["occlusion"])
        self.assertFalse(s["near"])

    def test_palm_ratio_uses_aspect(self):
        # 가로 0.1 이동, 16:9 영상이면 픽셀 길이는 세로 0.178 과 같다
        hand = make_hand({}, palm=0.0)
        hand[br.MIDDLE_MCP] = (hand[br.WRIST][0] + 0.1, hand[br.WRIST][1])
        self.assertAlmostEqual(br.palm_ratio(make_face(), hand, aspect=16 / 9), 0.1 * 16 / 9 / 0.2)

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


class C3RulesTest(unittest.TestCase):
    def test_euler_identity_and_yaw(self):
        import math
        self.assertEqual(tuple(round(v, 6) for v in br.euler_deg([[1, 0, 0], [0, 1, 0], [0, 0, 1]])), (0, 0, 0))
        a = math.radians(30)  # y축 30° 회전
        m = [[math.cos(a), 0, math.sin(a)], [0, 1, 0], [-math.sin(a), 0, math.cos(a)]]
        self.assertAlmostEqual(br.euler_deg(m)[1], 30.0)

    def test_gaze_ratio_center_and_side(self):
        face = make_face()
        face[br.R_EYE_OUT], face[br.R_EYE_IN] = (0.42, 0.47), (0.48, 0.47)
        face[br.L_EYE_IN], face[br.L_EYE_OUT] = (0.52, 0.47), (0.58, 0.47)
        face[br.R_IRIS], face[br.L_IRIS] = (0.45, 0.47), (0.55, 0.47)
        self.assertAlmostEqual(br.gaze_ratio(face), 0.5)
        face[br.R_IRIS], face[br.L_IRIS] = (0.43, 0.47), (0.53, 0.47)  # 둘 다 화면 왼쪽으로
        self.assertLess(br.gaze_ratio(face), 0.4)

    def test_gaze_vertical_ratio(self):
        face = make_face()
        face[br.R_EYE_OUT], face[br.R_EYE_IN] = (0.43, 0.47), (0.47, 0.47)  # 눈 폭 0.04
        face[br.L_EYE_IN], face[br.L_EYE_OUT] = (0.53, 0.47), (0.57, 0.47)
        face[br.R_LID_UP], face[br.R_LID_DOWN] = (0.45, 0.46), (0.45, 0.48)
        face[br.L_LID_UP], face[br.L_LID_DOWN] = (0.55, 0.46), (0.55, 0.48)
        face[br.R_IRIS], face[br.L_IRIS] = (0.45, 0.47), (0.55, 0.47)
        self.assertAlmostEqual(br.gaze_vertical_ratio(face), 0.5)
        face[br.R_IRIS], face[br.L_IRIS] = (0.45, 0.475), (0.55, 0.475)  # 아래로
        self.assertGreater(br.gaze_vertical_ratio(face), 0.5)
        face[br.R_LID_DOWN] = (0.45, 0.465)  # 간격 0.005 < 눈 폭 0.04 × 0.15 → 깜빡임
        self.assertIsNone(br.gaze_vertical_ratio(face))

    def test_gaze_offset_deg(self):
        base = {"yaw": 0, "gaze": 0.5, "look_lr": 0, "pitch": 0, "gaze_v": 0.5, "look_vert": 0}
        self.assertEqual(br.gaze_offset_deg(dict(base), base), (0, 0))
        h, v = br.gaze_offset_deg(dict(base, yaw=10), base)  # 고개만 10° 돌림
        self.assertAlmostEqual(h, 10 * br.GAZE_H_COEF["yaw"])
        self.assertEqual(v, 0)
        self.assertEqual(br.gaze_offset_deg(dict(base, pitch=None), base)[1], None)

    def test_blend_scores(self):
        s = br.blend_scores({"mouthSmileLeft": 0.6, "mouthSmileRight": 0.4})
        self.assertAlmostEqual(s["smile"], 0.5)
        self.assertEqual(s["brow_down"], 0.0)
        s = br.blend_scores({"eyeLookDownLeft": 0.5, "eyeLookDownRight": 0.3, "eyeLookUpLeft": 0.1})
        self.assertAlmostEqual(s["look_down"], 0.4)
        self.assertAlmostEqual(s["look_up"], 0.05)

    def test_drop_near_occlusion(self):
        segs = [br.Segment(1.0, 1.4), br.Segment(5.0, 5.3)]
        times = [i / 10 for i in range(80)]
        occl = [6.0 <= t < 7.0 for t in times]  # 5.3초 동작 0.7초 뒤 가림 → 버림
        self.assertEqual(br.drop_near(segs, times, occl, within_s=1.0), [segs[0]])

    def test_hair_touch_above_face(self):
        hand = make_hand({4: (0.45, 0.33), 8: (0.48, 0.34), 12: (0.5, 0.35)})
        self.assertTrue(br.hair_touch(make_face(), [hand]))
        self.assertFalse(br.hair_touch(make_face(), [make_hand({})]))

    def test_glasses_touch_near_bridge(self):
        hand = make_hand({8: (0.5, 0.455)})
        self.assertTrue(br.glasses_touch(make_face(), [hand]))
        self.assertFalse(br.glasses_touch(make_face(), [make_hand({8: (0.5, 0.58)})]))

    def test_short_events_keep_only_brief(self):
        times = [i / 10 for i in range(60)]
        flags = [5 <= i < 10 or 20 <= i < 50 for i in range(60)]  # 0.5초, 3초
        segs = br.short_events(times, flags, 0.1)
        self.assertEqual(len(segs), 1)
        self.assertAlmostEqual(segs[0].start_s, 0.5)

    def test_turning_points_ignore_jitter(self):
        times = [i / 10 for i in range(9)]
        vals = [0, 1, 0, 1, 0, 10, 0, 10, 0]  # 1° 흔들림은 무시, 10° 왕복은 3번 전환
        self.assertEqual(len(br.turning_points(times, vals, deadband=3)), 3)

    def test_oscillation_detects_shake_only(self):
        times = [i / 10 for i in range(60)]
        shake = [(-10 if (i // 4) % 2 else 10) if 10 <= i < 40 else 0 for i in range(60)]  # 0.4초마다 ±10°
        segs = br.oscillation_segments(times, shake, window_s=3.0, min_changes=4, min_range=15, deadband=5)
        self.assertEqual(len(segs), 1)
        self.assertLessEqual(segs[0].start_s, 1.5)
        small = [v / 4 for v in shake]  # 폭 5° → 해당 없음
        self.assertEqual(br.oscillation_segments(times, small, 3.0, 4, 15, 5), [])
        with_gap = [None if i == 20 else v for i, v in enumerate(shake)]  # 얼굴 미검출 프레임은 건너뜀
        self.assertEqual(len(br.oscillation_segments(times, with_gap, 3.0, 4, 15, 5)), 1)

    def test_baseline_and_transitions(self):
        self.assertEqual(br.baseline([1.0, None, 3.0, 9.0], [0, 1, 2, 5], until_s=3), 2.0)
        self.assertIsNone(br.baseline([None], [0], 3))
        self.assertEqual(br.count_transitions([False, True, True, False, True]), 2)


if __name__ == "__main__":
    unittest.main()
