"""AI-02: 규칙 판정과 두 모델 판정을 모아 사람 검수 목록(review.csv)을 만든다.

사람이 볼 것(needs_review):
- disagree: 두 모델 판정이 다르거나, 어느 한쪽이 unsure·오류
- rule_mismatch: 두 모델은 같은데 규칙 판정과 다름 (규칙 오탐·놓침 후보)
- spot_check: 셋 다 같음. 같은 이유로 같이 틀릴 수 있어 일부를 사람이 확인한다
review.csv 의 human_label 칸을 사람이 채우면 그게 정답 시간표가 된다.

사용 예:
    vision/.venv/Scripts/python vision/experiments/scripts/ai02_review.py <out>/p01_scripted <out>/p02_hand_variations
"""

from __future__ import annotations

import argparse
import csv
import json
import random
import sys
from pathlib import Path

RULE_YES_KINDS = {"candidate"}


def review_status(rule_yes: bool, labels: list[str]) -> str:
    """labels: 모델별 'yes'/'no'/'unsure'/'error'."""
    if len(set(labels)) != 1 or labels[0] not in ("yes", "no"):
        return "disagree"
    if (labels[0] == "yes") != rule_yes:
        return "rule_mismatch"
    return "agree"


def main() -> int:
    ap = argparse.ArgumentParser(description="AI-02 사람 검수 목록 만들기")
    ap.add_argument("segment_dirs", type=Path, nargs="+")
    ap.add_argument("--spot-ratio", type=float, default=0.3, help="셋 다 같은 구간 중 사람이 볼 비율")
    ap.add_argument("--seed", type=int, default=0)
    args = ap.parse_args()
    rng = random.Random(args.seed)

    for d in args.segment_dirs:
        cand = json.loads((d / "candidates.json").read_text(encoding="utf-8"))
        judg = json.loads((d / "judgments.json").read_text(encoding="utf-8"))
        rows = []
        for it in cand["items"]:
            j = judg.get(it["id"], {})
            names = sorted(j)
            labels = [j[n].get("label", "error") for n in names]
            rule_yes = it["kind"] in RULE_YES_KINDS
            status = review_status(rule_yes, labels) if names else "disagree"
            needs = status != "agree" or rng.random() < args.spot_ratio
            row = {"id": it["id"], "kind": it["kind"], "start_s": it["start_s"], "end_s": it["end_s"],
                   "rule": "yes" if rule_yes else "no", "rule_region": it["rule_region"] or ""}
            for n in names:
                short = n.split(":")[0]
                row[f"{short}_label"] = j[n].get("label", "error")
                row[f"{short}_region"] = j[n].get("region", "")
                row[f"{short}_occlusion"] = j[n].get("camera_occlusion", "")
            row.update({"status": status,
                        "needs_review": "yes" if needs else "",
                        "reason": "spot_check" if needs and status == "agree" else status,
                        "frames": " ".join(it["frames"]), "human_label": "", "human_note": ""})
            rows.append(row)
        out = d / "review.csv"
        with out.open("w", newline="", encoding="utf-8-sig") as f:  # 엑셀에서 한글 깨짐 방지
            w = csv.DictWriter(f, fieldnames=list(rows[0]))
            w.writeheader()
            w.writerows(rows)
        print(f"== {cand['video']}  구간 {len(rows)}개, 사람 검수 {sum(r['needs_review'] == 'yes' for r in rows)}개 → {out}")
        for r in rows:
            print(f"  {r['id']} {r['kind']:9s} {r['start_s']:6.2f}~{r['end_s']:6.2f}  규칙={r['rule']:3s} "
                  f"gpt={r.get('gpt_label', '-'):6s} gemini={r.get('gemini_label', '-'):6s} "
                  f"{r['status']:13s} {'검수' if r['needs_review'] else ''}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
