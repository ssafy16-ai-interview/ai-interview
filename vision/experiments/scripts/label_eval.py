"""AI-02 C-2: 사람 정답 시간표(CSV)와 감지 구간을 맞춰 정밀도·재현율·오탐 빈도·시작 지연을 잰다.

판정 규칙은 docs/spec/evaluation-criteria.md C-2 를 따른다.
- 같은 행동(type)끼리만, 시간 IoU 0.3 [임시] 이상인 쌍을 IoU 가 큰 것부터 1:1 로 짝짓는다.
- 애매(ambiguous=1) 정답은 짝짓기에서 뺀다. 그 구간과 겹친 감지는 오탐으로 세지 않고, 놓쳐도 놓침으로 세지 않는다.
- 관측 못 한 구간(얼굴 미검출 등)에 있는 정답은 놓침과 섞지 않고 따로 센다.

정답 CSV 열: video, type, start_s, end_s, region, ambiguous, note
- video 는 확장자를 뺀 영상 이름(ai02_features.py 출력 폴더 이름)과 같아야 한다.
- type 은 행동 이름(hand_near_face 등) 또는 MetricKey(HAND_NEAR_FACE 등). 대소문자는 가리지 않는다.
- 정답 행이 하나도 없는 행동은 "표시 안 함"인지 "행동 없음"인지 알 수 없다. 그래서 정답 파일에 한 번이라도
  나온 행동만 평가한다. 행동이 없는 영상도 평가에 넣으려면 --types 로 그 행동을 표시했다고 알려 준다.

두 사람 표시 일치도: --second-labels <두 번째 사람 CSV> (features 없이)

사용 예(영상·정답은 저장소 밖):
    vision/.venv/Scripts/python vision/experiments/scripts/label_eval.py --labels <data>/labels.csv \\
        <ai02 출력>/v01/features.json <ai02 출력>/v02/features.json --out <data>/label_eval.json
"""

from __future__ import annotations

import argparse
import csv
import json
import math
import statistics
import sys
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))  # vision/ (app 패키지)

from app.schemas.observation import metric_key  # noqa: E402

LABEL_FIELDS = ("video", "type", "start_s", "end_s", "region", "ambiguous", "note")
MIN_IOU = 0.3            # C-2 [임시]
OBSERVABLE_MIN = 0.5     # 정답 구간 중 관측 가능한 비율이 이보다 낮으면 "관측 불가 정답" [임시]
# C-2 통과 기준(제안) [임시]
PASS_PRECISION, PASS_RECALL, PASS_FP_PER_5MIN = 0.85, 0.80, 1.0
AGREEMENT_F1 = 0.8       # 두 사람 표시 일치 기준 (C-2) [임시]


@dataclass(frozen=True)
class Span:
    start_s: float
    end_s: float
    ambiguous: bool = False

    @property
    def length(self) -> float:
        return self.end_s - self.start_s


def normalize_type(name: str) -> str:
    """행동 이름이든 MetricKey 든 MetricKey 로 맞춘다(head_shake → HEAD_DIRECTION_CHANGE)."""
    return metric_key(name.strip().lower())


TRUE_VALUES = {"1", "1.0", "true", "y", "yes"}
FALSE_VALUES = {"", "0", "0.0", "false", "n", "no"}


def parse_ambiguous(value: str | None, n: int) -> bool:
    """엑셀이 저장하는 TRUE/FALSE 도 받는다. 모르는 값은 조용히 0 으로 두지 않고 멈춘다."""
    v = (value or "").strip().lower()
    if v in TRUE_VALUES:
        return True
    if v in FALSE_VALUES:
        return False
    raise ValueError(f"{n}번째 줄: ambiguous 값은 1/0 또는 TRUE/FALSE 여야 한다: {value!r}")


def load_labels(path: Path) -> dict[tuple[str, str], list[Span]]:
    """CSV → {(video, MetricKey): [Span]}. 형식이 틀리면 몇 번째 줄인지 알려 주고 멈춘다."""
    out: dict[tuple[str, str], list[Span]] = {}
    with path.open(encoding="utf-8-sig", newline="") as f:
        reader = csv.DictReader(f)
        missing = [c for c in LABEL_FIELDS if c not in (reader.fieldnames or [])]
        if missing:
            raise ValueError(f"정답 CSV 에 열이 없다: {missing}")
        for n, row in enumerate(reader, start=2):
            try:
                s, e = float(row["start_s"]), float(row["end_s"])
            except (TypeError, ValueError) as exc:  # 열이 모자라면 None → TypeError
                raise ValueError(f"{n}번째 줄: start_s/end_s 가 숫자가 아니다") from exc
            if not (math.isfinite(s) and math.isfinite(e)):
                raise ValueError(f"{n}번째 줄: start_s/end_s 가 유한한 수가 아니다")
            if e <= s:
                raise ValueError(f"{n}번째 줄: end_s 가 start_s 보다 커야 한다")
            amb = parse_ambiguous(row["ambiguous"], n)
            key = (row["video"].strip(), normalize_type(row["type"]))
            out.setdefault(key, []).append(Span(s, e, amb))
    return out


def iou(a: Span, b: Span) -> float:
    inter = min(a.end_s, b.end_s) - max(a.start_s, b.start_s)
    if inter <= 0:
        return 0.0
    return inter / (a.length + b.length - inter)


def match(dets: list[Span], labels: list[Span], min_iou: float = MIN_IOU) -> list[tuple[int, int]]:
    """IoU 가 큰 쌍부터 1:1 로 짝짓는다. 반환: (감지 번호, 정답 번호)."""
    pairs = sorted(((iou(d, l), di, li) for di, d in enumerate(dets) for li, l in enumerate(labels)),
                   reverse=True)
    used_d, used_l, out = set(), set(), []
    for v, di, li in pairs:
        if v < min_iou:
            break
        if di in used_d or li in used_l:
            continue
        used_d.add(di)
        used_l.add(li)
        out.append((di, li))
    return out


def covered(span: Span, intervals: list[Span]) -> float:
    """span 중 intervals 에 덮인 비율."""
    if span.length <= 0:
        return 0.0
    inside = sum(max(0.0, min(span.end_s, v.end_s) - max(span.start_s, v.start_s)) for v in intervals)
    return min(1.0, inside / span.length)


def count(dets: list[Span], labels: list[Span], valid: list[Span]) -> dict:
    """영상 하나·행동 하나의 개수. 비율은 여러 영상을 더한 뒤 rates() 로 낸다."""
    clear = [l for l in labels if not l.ambiguous]
    vague = [l for l in labels if l.ambiguous]
    pairs = match(dets, clear)
    hit_d = {d for d, _ in pairs}
    hit_l = {l for _, l in pairs}
    fp = ignored = 0
    for i, d in enumerate(dets):
        if i in hit_d:
            continue
        if any(iou(d, a) > 0 for a in vague):
            ignored += 1  # 애매 구간과 겹친 감지는 오탐으로 세지 않는다
        else:
            fp += 1
    fn = unobservable = 0
    for i, l in enumerate(clear):
        if i in hit_l:
            continue
        if covered(l, valid) < OBSERVABLE_MIN:
            unobservable += 1
        else:
            fn += 1
    return {"tp": len(pairs), "fp": fp, "fn": fn, "unobservable": unobservable, "ignored": ignored,
            "valid_s": round(sum(v.length for v in valid), 3),
            "start_delays_s": [round(dets[d].start_s - clear[l].start_s, 3) for d, l in pairs]}


def rates(c: dict) -> dict:
    tp, fp, fn = c["tp"], c["fp"], c["fn"]
    precision = tp / (tp + fp) if tp + fp else None
    recall = tp / (tp + fn) if tp + fn else None
    fp5 = fp / (c["valid_s"] / 300) if c["valid_s"] > 0 else None
    delays = c["start_delays_s"]
    out = {"precision": round(precision, 3) if precision is not None else None,
           "recall": round(recall, 3) if recall is not None else None,
           "fp_per_5min": round(fp5, 2) if fp5 is not None else None,
           "start_delay_s_median": round(statistics.median(delays), 3) if delays else None}
    out["passes"] = (precision is not None and recall is not None and fp5 is not None
                     and precision >= PASS_PRECISION and recall >= PASS_RECALL and fp5 <= PASS_FP_PER_5MIN)
    return out


def merge(counts: list[dict]) -> dict:
    total = {"tp": 0, "fp": 0, "fn": 0, "unobservable": 0, "ignored": 0, "valid_s": 0.0, "start_delays_s": []}
    for c in counts:
        for k in ("tp", "fp", "fn", "unobservable", "ignored"):
            total[k] += c[k]
        total["valid_s"] = round(total["valid_s"] + c["valid_s"], 3)
        total["start_delays_s"] += c["start_delays_s"]
    return total


def observation_spans(obs: dict) -> tuple[dict[str, list[Span]], dict[str, list[Span]]]:
    """observe() 결과 → (MetricKey 별 감지 구간, MetricKey 별 유효 관측 구간)."""
    dets: dict[str, list[Span]] = {}
    for e in obs.get("events", []):
        dets.setdefault(e["type"], []).append(Span(e["start_ms"] / 1000, e["end_ms"] / 1000))
    valid = {q["metric_key"]: [Span(s / 1000, e / 1000) for s, e in q["valid_intervals"]]
             for q in obs.get("quality", [])}
    return dets, valid


def evaluate(labels: dict[tuple[str, str], list[Span]], observations: dict[str, dict],
             types: set[str] | None = None) -> dict:
    """영상별 observe() 결과와 정답을 맞춰 행동별 개수·비율을 낸다.

    types: 표시한 행동(MetricKey). None 이면 정답 파일에 나온 행동만.
    """
    types = types if types is not None else {t for _, t in labels}
    per_type: dict[str, list[dict]] = {}
    for video, obs in observations.items():
        dets, valid = observation_spans(obs)
        for t in sorted(types):
            per_type.setdefault(t, []).append(count(dets.get(t, []), labels.get((video, t), []), valid.get(t, [])))
    report = {}
    for t, cs in per_type.items():
        total = merge(cs)
        report[t] = {**{k: total[k] for k in ("tp", "fp", "fn", "unobservable", "ignored", "valid_s")},
                     **rates(total)}
    unknown = sorted({v for v, _ in labels} - set(observations))
    return {"videos": sorted(observations), "labels_without_video": unknown, "by_type": report,
            "rules": {"min_iou": MIN_IOU, "observable_min": OBSERVABLE_MIN,
                      "pass": {"precision": PASS_PRECISION, "recall": PASS_RECALL, "fp_per_5min": PASS_FP_PER_5MIN}}}


def agreement(first: dict[tuple[str, str], list[Span]], second: dict[tuple[str, str], list[Span]]) -> dict:
    """두 사람이 따로 만든 정답 시간표의 일치도(C-2: F1 0.8 [임시] 미만이면 행동 정의 문장을 고친다).

    두 번째 사람의 표시를 감지 결과 자리에 놓고 같은 규칙으로 센다. 두 번째 사람의 애매 표시는 뺀다.
    관측 품질은 모르므로 관측 불가는 따로 세지 않는다.
    """
    report = {}
    for t in sorted({k for _, k in first} | {k for _, k in second}):
        videos = sorted({v for v, k in first if k == t} | {v for v, k in second if k == t})
        cs = []
        for v in videos:
            dets = [x for x in second.get((v, t), []) if not x.ambiguous]
            labels = first.get((v, t), [])
            end = max([x.end_s for x in dets + labels], default=0.0)
            cs.append(count(dets, labels, [Span(0.0, end)]))
        total = merge(cs)
        r = rates(total)
        p, rc = r["precision"], r["recall"]
        f1 = round(2 * p * rc / (p + rc), 3) if p and rc else 0.0
        report[t] = {"tp": total["tp"], "only_second": total["fp"], "only_first": total["fn"], "f1": f1,
                     "agrees": f1 >= AGREEMENT_F1}
    return report


def main() -> int:
    from app.pipelines.nonverbal import observe

    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--labels", type=Path, required=True)
    ap.add_argument("features", type=Path, nargs="*", help="ai02_features.py 가 만든 features.json")
    ap.add_argument("--second-labels", type=Path, help="두 번째 사람의 정답 CSV. 주면 두 사람 일치도만 낸다")
    ap.add_argument("--types", help="표시한 행동(쉼표 구분). 없으면 정답 파일에 나온 행동만")
    ap.add_argument("--baseline-s", type=float, default=3.0)
    ap.add_argument("--frame-s", type=float, default=0.1)
    ap.add_argument("--out", type=Path)
    args = ap.parse_args()

    labels = load_labels(args.labels)
    if args.second_labels:
        report = agreement(labels, load_labels(args.second_labels))
        print(json.dumps(report, ensure_ascii=False, indent=1))
        if args.out:
            args.out.write_text(json.dumps(report, ensure_ascii=False, indent=1), encoding="utf-8")
        return 0
    if not args.features:
        ap.error("features.json 을 하나 이상 주거나 --second-labels 를 준다")
    observations = {}
    for p in args.features:
        rows = json.loads(p.read_text(encoding="utf-8"))["rows"]
        observations[p.parent.name] = observe(rows, args.baseline_s, args.frame_s)
    types = {normalize_type(t) for t in args.types.split(",")} if args.types else None
    report = evaluate(labels, observations, types)
    text = json.dumps(report, ensure_ascii=False, indent=1)
    if args.out:
        args.out.write_text(text, encoding="utf-8")
    print(f"{'행동':24s} {'TP':>3} {'FP':>3} {'FN':>3} {'관측불가':>4} {'정밀도':>6} {'재현율':>6} {'오탐/5분':>7} 통과")
    for t, r in report["by_type"].items():
        print(f"{t:24s} {r['tp']:>3} {r['fp']:>3} {r['fn']:>3} {r['unobservable']:>6} "
              f"{r['precision'] if r['precision'] is not None else '-':>8} "
              f"{r['recall'] if r['recall'] is not None else '-':>8} "
              f"{r['fp_per_5min'] if r['fp_per_5min'] is not None else '-':>8} {'O' if r['passes'] else 'X'}")
    if report["labels_without_video"]:
        print("정답은 있는데 감지 결과가 없는 영상:", ", ".join(report["labels_without_video"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
