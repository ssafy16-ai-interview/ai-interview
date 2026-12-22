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
        self.assertEqual(turns[0]["rubric_version"], "nonverbal-v2")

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



class ReviewRegressionTest(unittest.TestCase):
    """코드 리뷰 12-06 에서 재현된 것들."""

    def test_event_does_not_span_unobserved_frames(self):
        # 4~7초 yaw 30°, 그 사이 5.4~5.7초(3프레임) 얼굴 없음 → 이벤트가 그 틈을 덮지 않는다
        rows = [row(i / 10, yaw=30.0 if 40 <= i < 70 else 0.0, face=not (54 <= i < 57)) for i in range(90)]
        out = observe(rows)
        valid = {q["metric_key"]: q["valid_intervals"] for q in out["quality"]}
        for e in out["events"]:
            ivs = valid[e["type"]]
            self.assertTrue(any(s <= e["start_ms"] and e["end_ms"] <= t for s, t in ivs), (e["type"], e["start_ms"], e["end_ms"], ivs))
        self.assertTrue([e for e in out["events"] if e["type"] == "HEAD_TURN"])

    def test_head_shake_does_not_bridge_long_face_loss(self):
        # 4.4~5.0초와 6.4~7.0초에만 좌우로 흔듦, 사이 1.4초 얼굴 없음 → 두 조각을 이어 흔들기로 보지 않는다
        def yaw(i):
            return 20.0 if (44 <= i < 50 or 64 <= i < 70) and i % 2 else 0.0
        rows = [row(i / 10, yaw=yaw(i), face=not (50 <= i < 64)) for i in range(100)]
        out = observe(rows)
        valid = {q["metric_key"]: q["valid_intervals"] for q in out["quality"]}
        for e in out["events"]:
            if e["type"] == "HEAD_DIRECTION_CHANGE":
                self.assertTrue(any(s <= e["start_ms"] and e["end_ms"] <= t for s, t in valid[e["type"]]), e)

    def test_head_shake_measurement_matches_rule(self):
        # 2~6초 동안 0.2초마다 0↔20° → 흔들기 이벤트의 direction_changes 는 판정 기준(4회) 이상이어야 한다
        rows = [row(i / 10, yaw=20.0 if 20 <= i < 60 and (i // 2) % 2 else 0.0) for i in range(80)]
        ev = [e for e in observe(rows)["events"] if e["type"] == "HEAD_DIRECTION_CHANGE"]
        self.assertTrue(ev)
        from app.detectors import rules as br
        self.assertGreaterEqual(ev[0]["measurements"]["direction_changes"], br.SHAKE_CHANGES)

    def test_distribution_with_few_values(self):
        from app.pipelines.nonverbal import dist
        d = dist(list(range(1, 11)))
        self.assertLessEqual(d["p5"], d["median"])
        self.assertGreaterEqual(d["p95"], d["median"])
        self.assertEqual(dist([3.0])["p95"], 3.0)

    def test_same_timestamps_do_not_divide_by_zero(self):
        out = observe([row(1.0), row(1.0)])
        self.assertIn("summary", out)


class DroppedFramesTest(unittest.TestCase):
    """12-21 리허설(라운드 a251b8ac): 브라우저가 16초 뒤부터 약 2fps 로만 프레임을 보냈다.

    빠진 프레임은 행이 아예 없다. 행이 없는 1초 이하의 틈은 앞뒤 관측으로 잇는다(관측했는데 행동이 없던 프레임은 잇지 않는다).
    """

    @staticmethod
    def sparse(n_dense=40, until=10.0, step=0.6, **flags):
        # 0~4초는 10fps(기준값), 그 뒤 until 까지 step 초 간격(리허설 실측 프레임 간격 0.5~0.6초). flags: 이름 → (시작, 끝) 초
        times = [i / 10 for i in range(n_dense)]
        t = n_dense / 10
        while t < until:
            times.append(round(t, 3))
            t += step
        out = []
        for tt in times:
            kw = {}
            for name, (a, b) in flags.items():
                on = a <= tt < b
                if name == "yaw":
                    kw["yaw"] = 30.0 if on else 0.0
                elif name == "near":
                    kw.update(near=on, region="chin_cheek" if on else None, points=10 if on else 0)
                else:
                    kw[name] = on
            out.append(row(tt, **kw))
        return out

    def events(self, rows, kind):
        return [(e["start_ms"], e["end_ms"]) for e in observe(rows)["events"] if e["type"] == kind]

    def test_sparse_frames_keep_head_turn_chin_rest_and_hair(self):
        # 리허설 재현: 고개 돌림·턱 괴기·머리 만지기를 0.6초 간격 프레임으로만 봤다
        rows = self.sparse(until=16.0, yaw=(5.0, 7.5), near=(8.0, 11.0), hair=(12.0, 13.5))
        self.assertEqual(self.events(rows, "HEAD_TURN"), [(5200, 7100)])
        self.assertEqual(self.events(rows, "HAND_NEAR_FACE"), [(8200, 10700)])
        # 한 동작이 프레임 하나짜리 조각으로 쪼개지거나 사라지지 않는다
        self.assertEqual(self.events(rows, "HAIR_TOUCH"), [(12400, 13100)])

    def test_observed_frame_without_behavior_still_splits(self):
        # 0.4초 간격으로 참·거짓·참·참: 거짓 프레임은 관측한 것이라 그 앞뒤를 잇지 않는다
        rows = [row(i / 10) for i in range(40)] + [row(t, hair=h) for t, h in
                                                   ((5.0, True), (5.4, False), (5.8, True), (6.2, True), (6.6, False))]
        self.assertEqual(self.events(rows, "HAIR_TOUCH"), [(5800, 6300)])

    def test_long_drop_is_not_bridged(self):
        # 1초 넘게 프레임이 오지 않은 틈은 잇지 않는다: 1.5초 간격이면 고개 돌림 구간을 만들지 않는다
        rows = self.sparse(until=12.0, step=1.5, yaw=(4.0, 12.0))
        self.assertEqual(self.events(rows, "HEAD_TURN"), [])

    def test_sparse_quality_reports_real_fps(self):
        # 이어 붙인 유효 구간의 fps 는 실제 도착 fps(2fps)라 LOW_FPS 가 붙는다(전에는 프레임마다 0.1초 구간이라 10fps 로 보였다)
        rows = [row(i / 2) for i in range(20)]
        q = {x["metric_key"]: x for x in observe(rows)["quality"]}["HAIR_TOUCH"]
        self.assertEqual(q["valid_intervals"], [[0, 9600]])
        self.assertIn("LOW_FPS", q["quality_flags"])

    def test_face_loss_rows_are_not_bridged(self):
        # 행이 있는데 얼굴이 없는 프레임은 관측 못 함으로 남는다(이어 붙이지 않는다)
        rows = [row(i / 2, face=i != 5) for i in range(10)]
        q = observe(rows)["quality"][0]
        self.assertEqual(len(q["valid_intervals"]), 2)

class ShorterMinimumTest(unittest.TestCase):
    """nonverbal-v2 (12-22): 최소 지속 시간을 줄였다. 손 0.5초, 고개 돌림 0.8초, 시선 1.2초, 고개 숙임 1.0초 (ai-02-behavior.md 10차)."""

    @staticmethod
    def rows(n=80, **spans):
        # 10fps, 0~3초는 정면(기준값). spans: 이름 → (시작 프레임, 끝 프레임)
        out = []
        for i in range(n):
            kw = {}
            for name, (a, b) in spans.items():
                on = a <= i < b
                if name == "yaw":
                    kw["yaw"] = 30.0 if on else 0.0
                elif name == "pitch":
                    kw["pitch"] = 25.0 if on else 0.0
                elif name == "look_lr":
                    kw["look_lr"] = 2.0 if on else 0.0  # 가로 약 19.6° (GAZE_H_COEF look_lr 9.8)
                elif name == "near":
                    kw.update(near=on, region="eyes" if on else None, points=5 if on else 0)
                else:
                    kw[name] = on
            out.append(row(i / 10, **kw))
        return out

    def kinds(self, rows):
        return [(e["type"], e["start_ms"], e["end_ms"]) for e in observe(rows)["events"]]

    def test_short_hand_near_face_is_kept(self):
        self.assertEqual(self.kinds(self.rows(near=(40, 46))), [("HAND_NEAR_FACE", 4000, 4600)])
        self.assertEqual(self.kinds(self.rows(near=(40, 44))), [])

    def test_short_head_turn_is_kept(self):
        self.assertEqual(self.kinds(self.rows(yaw=(40, 49))), [("HEAD_TURN", 4000, 4900)])
        self.assertEqual(self.kinds(self.rows(yaw=(40, 47))), [])

    def test_gaze_away_needs_more_than_head_turn(self):
        # 말하며 잠깐 내려다보는 시선이 많아 시선은 1.2초로 덜 줄였다
        self.assertEqual(self.kinds(self.rows(look_lr=(40, 53))), [("GAZE_AWAY", 4000, 5300)])
        self.assertEqual(self.kinds(self.rows(look_lr=(40, 51))), [])

    def test_short_head_down_is_kept(self):
        self.assertEqual(self.kinds(self.rows(pitch=(40, 51))), [("HEAD_DOWN", 4000, 5100)])
        self.assertEqual(self.kinds(self.rows(pitch=(40, 49))), [])

    def test_short_glasses_touch_stays_glasses(self):
        # 안경을 만지는 손가락도 얼굴 상자 안이라 near 가 함께 켜진다. 1초 미만이면 안경 만지기로만 센다
        self.assertEqual(self.kinds(self.rows(near=(40, 46), glasses=(40, 46))), [("GLASSES_TOUCH", 4000, 4600)])
        # 1초 이상 손을 대고 있으면 얼굴 쪽 손으로 센다(전과 같다)
        self.assertEqual(self.kinds(self.rows(near=(40, 52), glasses=(40, 52))), [("HAND_NEAR_FACE", 4000, 5200)])


class GazeDiagnosticsTest(unittest.TestCase):
    """12-22 시연에서 눈만 옆으로 돌린 시선을 놓쳤는데 프레임 값이 없어 원인을 가릴 수 없었다(ai-02-behavior.md 11차).
    요약에 최소 시간 전 가장 긴 이탈과, 각도는 넘었지만 고개·손 때문에 뺀 프레임 수를 남긴다."""

    rows = staticmethod(ShorterMinimumTest.rows)

    def test_short_glance_is_visible_in_summary_without_event(self):
        out = observe(self.rows(look_lr=(40, 50)))  # 눈만 약 19.6°, 1.0초 → 1.2초 미만이라 이벤트 없음
        self.assertEqual([e["type"] for e in out["events"]], [])
        self.assertEqual(out["summary"]["gaze_off_longest_s"], 1.0)
        self.assertEqual(out["summary"]["gaze_far_excluded_frames"], 0)

    def test_hand_frames_inside_a_glance_are_counted_as_excluded(self):
        # 2초 시선 가운데 0.6초 손이 얼굴 근처 → 시선이 0.7초 두 조각으로 갈려 이벤트 없음
        out = observe(self.rows(look_lr=(60, 80), near=(67, 73)))
        self.assertNotIn("GAZE_AWAY", [e["type"] for e in out["events"]])
        self.assertEqual(out["summary"]["gaze_off_longest_s"], 0.7)
        self.assertEqual(out["summary"]["gaze_far_excluded_frames"], 6)


if __name__ == "__main__":
    unittest.main()
