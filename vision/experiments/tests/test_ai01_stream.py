import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import ai01_stream as s  # noqa: E402


class StreamQueueTest(unittest.TestCase):
    def test_fast_worker_leaves_only_last_frame(self):
        r = s.queue_backlog([0.0, 0.1, 0.2], [0.05, 0.05, 0.05])
        self.assertAlmostEqual(r["tail_after_last_frame_s"], 0.05)
        self.assertAlmostEqual(r["max_lag_s"], 0.05)

    def test_slow_worker_accumulates_backlog(self):
        # 100ms 마다 오는데 150ms 씩 걸리면 50ms 씩 밀린다
        r = s.queue_backlog([0.0, 0.1, 0.2, 0.3], [0.15] * 4)
        self.assertAlmostEqual(r["tail_after_last_frame_s"], 0.3)
        self.assertAlmostEqual(r["max_lag_s"], 0.3)

    def test_empty(self):
        self.assertEqual(s.queue_backlog([], [])["tail_after_last_frame_s"], 0.0)


if __name__ == "__main__":
    unittest.main()
