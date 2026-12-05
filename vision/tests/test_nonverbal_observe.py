import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))  # vision/

from app.pipelines.nonverbal import observe  # noqa: E402
from app.schemas.observation import metric_key, to_ms  # noqa: E402


def row(t, yaw=0.0, face=True, **kw):
    if not face:
        return {"t": t, "face": False}
    r = {"t": t, "face": True, "yaw": yaw, "pitch": 0.0, "roll": 0.0, "gaze": 0.5, "gaze_v": 0.5,
         "look_down": 0.1, "look_up": 0.1, "look_lr": 0.0, "brow_down": 0.1, "smile": 0.0,
         "cx": 0.5, "fw": 0.2, "near": False, "occlusion": False, "region": None, "points": 0,
         "hair": False, "glasses": False}
    r.update(kw)
    return r


class ObserveTest(unittest.TestCase):
    def test_head_turn_event_in_ms_with_measurements(self):
        # 0~3초 정면(기준값 yaw 0), 4~6초 yaw 30° → 고개 돌림 1.5초 이상
        rows = [row(i / 10, yaw=30.0 if 40 <= i < 60 else 0.0) for i in range(80)]
        out = observe(rows)
        turns = [e for e in out["events"] if e["type"] == "HEAD_TURN"]
        self.assertEqual(len(turns), 1)
        self.assertEqual((turns[0]["start_ms"], turns[0]["end_ms"]), (4000, 6000))
        self.assertEqual(turns[0]["measurements"]["max_abs_yaw_delta_deg"], 30.0)
        self.assertEqual(turns[0]["rubric_version"], "nonverbal-v1")

    def test_hand_near_face_event_has_region(self):
        rows = [row(i / 10, near=20 <= i < 40, region="chin_cheek" if 20 <= i < 40 else None,
                    points=5 if 20 <= i < 40 else 0) for i in range(60)]
        ev = [e for e in observe(rows)["events"] if e["type"] == "HAND_NEAR_FACE"]
        self.assertEqual(len(ev), 1)
        self.assertEqual(ev[0]["measurements"], {"region": "chin_cheek", "max_points": 5})

    def test_missing_face_is_excluded_from_valid_intervals(self):
        rows = [row(i / 10, face=not (30 <= i < 50)) for i in range(80)]
        q = observe(rows)["quality"]
        self.assertTrue(q)
        self.assertEqual(q[0]["valid_intervals"], [[0, 3000], [5000, 8000]])
        self.assertIn("FACE_NOT_DETECTED", q[0]["quality_flags"])
        # 얼굴이 없던 구간에는 행동 이벤트가 생기지 않는다(0 이나 "없음"으로 만들지 않음)
        self.assertFalse([e for e in observe(rows)["events"] if 3000 <= e["start_ms"] < 5000])

    def test_no_baseline_flag_when_face_missing_at_start(self):
        rows = [row(i / 10, face=i >= 40) for i in range(80)]
        q = {x["metric_key"]: x for x in observe(rows, baseline_s=3.0)["quality"]}
        self.assertIn("NO_BASELINE", q["HEAD_TURN"]["quality_flags"])
        self.assertNotIn("NO_BASELINE", q["SMILE"]["quality_flags"])

    def test_hand_metrics_keep_occluded_frames_as_valid(self):
        # 10초 중 4~6초에 손이 얼굴을 가림: 손 지표는 10초 전부, 얼굴 지표는 가린 2초를 뺀다
        rows = [row(i / 10, near=4 <= i / 10 < 6, occlusion=4 <= i / 10 < 6, region="cheek" if 4 <= i / 10 < 6 else None,
                    points=3 if 4 <= i / 10 < 6 else 0) for i in range(100)]
        q = {x["metric_key"]: x for x in observe(rows, baseline_s=3.0)["quality"]}

        def total(k):
            return sum(e - s for s, e in q[k]["valid_intervals"])

        self.assertGreater(total("HAND_NEAR_FACE"), total("SMILE") + 1500)
        self.assertNotIn("HAND_OCCLUSION", q["HAND_NEAR_FACE"]["quality_flags"])
        self.assertIn("HAND_OCCLUSION", q["SMILE"]["quality_flags"])

    def test_names_and_ms(self):
        self.assertEqual(metric_key("head_shake"), "HEAD_DIRECTION_CHANGE")
        self.assertEqual(metric_key("gaze_away"), "GAZE_AWAY")
        self.assertEqual(to_ms(1.2345), 1234)
        self.assertEqual(observe([]), {"events": [], "quality": [], "summary": {}})


if __name__ == "__main__":
    unittest.main()
