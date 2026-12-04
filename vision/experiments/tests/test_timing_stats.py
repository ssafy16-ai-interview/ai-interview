import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

from timing_stats import StageTimes, compare_presence, hold_last, percentile, project_seconds  # noqa: E402


class PercentileTest(unittest.TestCase):
    def test_nearest_rank(self):
        values = [5.0, 1.0, 3.0, 2.0, 4.0]
        self.assertEqual(percentile(values, 50), 3.0)
        self.assertEqual(percentile(values, 95), 5.0)
        self.assertEqual(percentile(values, 0), 1.0)
        self.assertEqual(percentile(values, 100), 5.0)

    def test_empty_is_nan_not_zero(self):
        self.assertTrue(math.isnan(percentile([], 50)))

    def test_out_of_range(self):
        with self.assertRaises(ValueError):
            percentile([1.0], 101)


class StageTimesTest(unittest.TestCase):
    def test_summary_in_ms(self):
        st = StageTimes()
        for s in (0.010, 0.020, 0.030):
            st.add(s)
        summary = st.summary()
        self.assertEqual(summary["count"], 3)
        self.assertEqual(summary["total_s"], 0.06)
        self.assertEqual(summary["p50_ms"], 20.0)
        self.assertEqual(summary["max_ms"], 30.0)

    def test_empty_summary_has_no_numbers(self):
        summary = StageTimes().summary()
        self.assertEqual(summary["count"], 0)
        self.assertIsNone(summary["p50_ms"])


class ProjectTest(unittest.TestCase):
    def test_linear_projection(self):
        self.assertEqual(project_seconds(24.42, 71.4), 102.6)

    def test_zero_duration(self):
        self.assertIsNone(project_seconds(10.0, 0))


class PresenceTest(unittest.TestCase):
    def test_hold_last_fills_skipped(self):
        self.assertEqual(hold_last([None, True, None, False, None]), [False, True, True, False, False])

    def test_every_other_frame_vs_base(self):
        base = [False, True, True, True, False, False]
        half = [False, None, True, None, False, None]  # 1프레임 늦게 잡고 1프레임 늦게 놓친다
        r = compare_presence(base, half)
        self.assertEqual(r["base_positive"], 3)
        self.assertEqual(r["recall"], round(2 / 3, 4))
        self.assertEqual(r["agreement"], round(5 / 6, 4))

    def test_no_positive_has_no_recall(self):
        self.assertIsNone(compare_presence([False, False], [False, None])["recall"])

    def test_length_mismatch(self):
        with self.assertRaises(ValueError):
            compare_presence([True], [True, False])


if __name__ == "__main__":
    unittest.main()
