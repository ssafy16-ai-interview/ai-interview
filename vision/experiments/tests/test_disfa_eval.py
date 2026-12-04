import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import disfa_eval as de  # noqa: E402


class DisfaEvalTest(unittest.TestCase):
    def test_load_labels_expands_runs(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "l.txt"
            p.write_text("# 주석\nSN001_au12|0x2 3x1 1x2\n", encoding="utf-8")
            self.assertEqual(de.load_labels(p)["SN001_au12"].tolist(), [0, 0, 3, 1, 1])

    def test_prf(self):
        pred = np.array([True, True, False, False])
        y = np.array([True, False, True, False])
        self.assertEqual(de.prf(pred, y), {"precision": 0.5, "recall": 0.5, "f1": 0.5})
        self.assertEqual(de.prf(np.array([False]), np.array([False]))["f1"], 0.0)

    def test_best_threshold_separates(self):
        s = np.array([0.1, 0.2, 0.6, 0.7])
        y = np.array([False, False, True, True])
        th = de.best_threshold(s, y)
        self.assertTrue(0.2 < th <= 0.6)


if __name__ == "__main__":
    unittest.main()
