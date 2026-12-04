import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import behavior_rules as br  # noqa: E402
import charades_eval as ce  # noqa: E402


class CharadesEvalTest(unittest.TestCase):
    def test_intervals_pick_one_class(self):
        row = {"actions": "c020 0.00 5.60;c144 13.50 18.90;c144 20.00 22.00"}
        self.assertEqual(ce.intervals(row, "c144"), [(13.5, 18.9), (20.0, 22.0)])
        self.assertEqual(ce.intervals({"actions": ""}, "c144"), [])

    def test_overlaps(self):
        seg = br.Segment(10.0, 12.0)
        self.assertTrue(ce.overlaps(seg, 11.0, 15.0))
        self.assertFalse(ce.overlaps(seg, 12.0, 15.0))

    def test_face_rate_inside_interval(self):
        rows = [{"t": 0.0, "face": True}, {"t": 1.0, "face": False}, {"t": 2.0, "face": True}, {"t": 5.0, "face": False}]
        self.assertAlmostEqual(ce.face_rate(rows, 0.0, 2.0), 2 / 3)
        self.assertEqual(ce.face_rate(rows, 3.0, 4.0), 0.0)


if __name__ == "__main__":
    unittest.main()
