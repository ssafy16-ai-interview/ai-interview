import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import ai02_shotlist as shot  # noqa: E402
import label_eval as le  # noqa: E402


class ShotListTest(unittest.TestCase):
    def test_every_take_fits_the_recording_limit_and_repeats_each_behavior(self):
        for take, (moves, decoys) in shot.TAKES.items():
            plan = shot.timeline(take)
            self.assertLessEqual(plan[-1][0] + shot.SLOT_S, shot.MAX_S, take)
            self.assertEqual(len(plan), len(moves) * shot.REPEATS + len(decoys) * shot.DECOY_REPEATS, take)
            starts = [start for start, _ in plan]
            self.assertEqual(starts[0], shot.BASELINE_S)
            self.assertTrue(all(b - a == shot.SLOT_S for a, b in zip(starts, starts[1:])))

    def test_draft_labels_load_in_label_eval_without_decoys(self):
        with tempfile.TemporaryDirectory() as tmp:
            with patch.object(sys, "argv", ["ai02_shotlist.py", "--person", "p1", "--out", tmp]):
                self.assertEqual(shot.main(), 0)
            labels = le.load_labels(Path(tmp) / "p1_A_hands.csv")
            counts = {key: len(spans) for key, spans in labels.items()}
            self.assertEqual(counts, {("p1_A_hands", "HAND_NEAR_FACE"): 10, ("p1_A_hands", "HAIR_TOUCH"): 5,
                                      ("p1_A_hands", "GLASSES_TOUCH"): 5})
            head = le.load_labels(Path(tmp) / "p1_B_head.csv")
            self.assertIn(("p1_B_head", "HEAD_DIRECTION_CHANGE"), head)
            sheet = (Path(tmp) / "p1_C_body_face.md").read_text(encoding="utf-8")
            self.assertIn("행동 아님", sheet)
            self.assertIn("p1_C_body_face.mp4", sheet)


if __name__ == "__main__":
    unittest.main()
