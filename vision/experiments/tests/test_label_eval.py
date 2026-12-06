import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))

import label_eval as le  # noqa: E402
from label_eval import Span  # noqa: E402


def obs(events, valid, key="HAND_NEAR_FACE"):
    """observe() 결과 모양: events 는 (시작 초, 끝 초) 목록, valid 는 유효 관측 구간 (초)."""
    return {"events": [{"type": key, "start_ms": int(s * 1000), "end_ms": int(e * 1000)} for s, e in events],
            "quality": [{"metric_key": key, "valid_intervals": [[int(s * 1000), int(e * 1000)] for s, e in valid]}]}


class MatchTest(unittest.TestCase):
    def test_iou(self):
        self.assertAlmostEqual(le.iou(Span(0, 2), Span(1, 3)), 1 / 3)
        self.assertEqual(le.iou(Span(0, 1), Span(2, 3)), 0.0)

    def test_greedy_one_to_one_by_largest_iou(self):
        # 감지 하나가 정답 둘과 겹쳐도 한 쌍만 된다. IoU 가 큰 쪽(정답 1번: 0.75 > 0번: 0.67)과 짝짓는다
        dets = [Span(10, 12)]
        labels = [Span(9, 12), Span(10.5, 12)]
        self.assertEqual(le.match(dets, labels), [(0, 1)])
        # 두 번째 감지가 오면 남은 정답 0번과 짝지어진다
        self.assertEqual(sorted(le.match([Span(10, 12), Span(9, 11.5)], labels)), [(0, 1), (1, 0)])

    def test_below_min_iou_is_not_a_pair(self):
        self.assertEqual(le.match([Span(0, 10)], [Span(9, 10)]), [])  # IoU 0.1


class CountTest(unittest.TestCase):
    valid = [Span(0, 60)]

    def test_tp_fp_fn_and_start_delay(self):
        dets = [Span(10.4, 12), Span(30, 31)]
        labels = [Span(10, 12), Span(50, 52)]
        c = le.count(dets, labels, self.valid)
        self.assertEqual((c["tp"], c["fp"], c["fn"]), (1, 1, 1))
        self.assertEqual(c["start_delays_s"], [0.4])

    def test_ambiguous_label_neither_fp_nor_fn(self):
        dets = [Span(20, 21)]
        labels = [Span(19.5, 21.5, ambiguous=True), Span(40, 41, ambiguous=True)]
        c = le.count(dets, labels, self.valid)
        self.assertEqual((c["tp"], c["fp"], c["fn"], c["ignored"]), (0, 0, 0, 1))

    def test_label_in_unobservable_time_counted_apart(self):
        # 얼굴을 못 찾은 30~40초 안의 정답은 놓침이 아니라 관측 불가
        c = le.count([], [Span(32, 34), Span(10, 12)], [Span(0, 30), Span(40, 60)])
        self.assertEqual((c["fn"], c["unobservable"]), (1, 1))

    def test_rates_and_pass_criteria(self):
        r = le.rates({"tp": 9, "fp": 1, "fn": 1, "valid_s": 600.0, "start_delays_s": [0.2, 0.4, 0.6]})
        self.assertEqual((r["precision"], r["recall"], r["fp_per_5min"]), (0.9, 0.9, 0.5))
        self.assertEqual(r["start_delay_s_median"], 0.4)
        self.assertTrue(r["passes"])
        self.assertFalse(le.rates({"tp": 0, "fp": 0, "fn": 0, "valid_s": 0.0, "start_delays_s": []})["passes"])


class EvaluateTest(unittest.TestCase):
    def test_sums_over_videos_and_marks_missing_video(self):
        labels = {("v1", "HAND_NEAR_FACE"): [Span(10, 12)], ("v2", "HAND_NEAR_FACE"): [Span(5, 7)],
                  ("v3", "HAND_NEAR_FACE"): [Span(1, 2)]}
        observations = {"v1": obs([(10, 12)], [(0, 60)]), "v2": obs([(40, 42)], [(0, 60)])}
        r = le.evaluate(labels, observations)
        h = r["by_type"]["HAND_NEAR_FACE"]
        self.assertEqual((h["tp"], h["fp"], h["fn"], h["valid_s"]), (1, 1, 1, 120.0))
        self.assertEqual(r["labels_without_video"], ["v3"])

    def test_video_without_labels_counts_detections_as_fp_only_when_type_marked(self):
        observations = {"v1": obs([(10, 12)], [(0, 60)])}
        self.assertEqual(le.evaluate({}, observations)["by_type"], {})  # 표시한 행동이 없으면 평가 안 함
        r = le.evaluate({}, observations, types={"HAND_NEAR_FACE"})
        self.assertEqual(r["by_type"]["HAND_NEAR_FACE"]["fp"], 1)


class AgreementTest(unittest.TestCase):
    def test_f1_between_two_annotators(self):
        a = {("v1", "HAND_NEAR_FACE"): [Span(10, 12), Span(30, 32), Span(50, 52)]}
        b = {("v1", "HAND_NEAR_FACE"): [Span(10.3, 12.2), Span(30, 31.8), Span(70, 71), Span(80, 81, ambiguous=True)]}
        r = le.agreement(a, b)["HAND_NEAR_FACE"]
        self.assertEqual((r["tp"], r["only_first"], r["only_second"]), (2, 1, 1))
        self.assertAlmostEqual(r["f1"], 0.667, places=3)
        self.assertFalse(r["agrees"])


class LoadLabelsTest(unittest.TestCase):
    def write(self, text):
        f = tempfile.NamedTemporaryFile("w", suffix=".csv", delete=False, encoding="utf-8")
        f.write(text)
        f.close()
        return Path(f.name)

    def test_reads_rows_and_normalizes_type(self):
        p = self.write("video,type,start_s,end_s,region,ambiguous,note\n"
                       "v1,hand_near_face,1.0,2.5,chin_cheek,0,\n"
                       "v1,head_shake,5,8,,1,애매\n")
        labels = le.load_labels(p)
        self.assertEqual(labels[("v1", "HAND_NEAR_FACE")], [Span(1.0, 2.5, False)])
        self.assertEqual(labels[("v1", "HEAD_DIRECTION_CHANGE")], [Span(5.0, 8.0, True)])

    def test_type_is_case_insensitive(self):
        # 코드 리뷰 12-06: 대문자 HEAD_SHAKE 가 HEAD_DIRECTION_CHANGE 로 바뀌지 않았다
        for name in ("head_shake", "HEAD_SHAKE", "Head_Shake", "HEAD_DIRECTION_CHANGE"):
            self.assertEqual(le.normalize_type(name), "HEAD_DIRECTION_CHANGE", name)
        self.assertEqual(le.normalize_type(" Hand_Near_Face "), "HAND_NEAR_FACE")

    def test_ambiguous_accepts_spreadsheet_booleans_and_rejects_unknown(self):
        head = "video,type,start_s,end_s,region,ambiguous,note\n"
        for v in ("1", "TRUE", "yes", "Y", "1.0"):
            self.assertTrue(le.load_labels(self.write(head + f"v1,hand_near_face,1,2,,{v},\n"))[("v1", "HAND_NEAR_FACE")][0].ambiguous, v)
        for v in ("", "0", "FALSE", "no", "0.0"):
            self.assertFalse(le.load_labels(self.write(head + f"v1,hand_near_face,1,2,,{v},\n"))[("v1", "HAND_NEAR_FACE")][0].ambiguous, v)
        with self.assertRaisesRegex(ValueError, "2번째 줄: ambiguous"):
            le.load_labels(self.write(head + "v1,hand_near_face,1,2,,x,\n"))

    def test_short_row_and_nan_report_line_number(self):
        head = "video,type,start_s,end_s,region,ambiguous,note\n"
        with self.assertRaisesRegex(ValueError, "2번째 줄"):
            le.load_labels(self.write(head + "v1,hand_near_face\n"))
        with self.assertRaisesRegex(ValueError, "2번째 줄"):
            le.load_labels(self.write(head + "v1,hand_near_face,nan,2,,0,\n"))

    def test_rejects_bad_rows_with_line_number(self):
        p = self.write("video,type,start_s,end_s,region,ambiguous,note\nv1,hand_near_face,3,2,,0,\n")
        with self.assertRaisesRegex(ValueError, "2번째 줄"):
            le.load_labels(p)
        with self.assertRaisesRegex(ValueError, "열이 없다"):
            le.load_labels(self.write("video,type,start_s\nv1,x,1\n"))


if __name__ == "__main__":
    unittest.main()
