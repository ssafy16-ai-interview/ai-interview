"""질문 검토 단계 사람 평가 집계.

PostingAnalysisSmokeTest.comparesWithAndWithoutReview 가 만든 두 파일을 읽는다.
  question-review-eval.csv  사람이 「실제로_나올_법함(O/X)」 칸을 채운 파일(모드는 숨김)
  question-review-key.csv   정답 키(모드, 최종 여부, 검토 판단)

계산:
  1. 모드별 최종 질문의 O 비율(검토 없음 off vs 검토 있음 review)
  2. 검토 판단과 사람 판단의 일치율: 검토가 본 후보(검토_판단 O/X) 중 사람이 표시한 것.
     검토 판단 O = 검토가 빼지 않았고 나올 법함 점수 3 이상, X = 그 밖.
  3. 검토가 고르지 않은 후보의 O 비율(검토가 좋은 질문을 버렸는지)

빈 칸은 세지 않는다. 표준 라이브러리만 쓴다.
사용: python question_review_score.py question-review-eval.csv question-review-key.csv
"""
import csv
import sys

MARK = "실제로_나올_법함(O/X)"


def read(path):
    with open(path, encoding="utf-8-sig", newline="") as f:
        return {row["id"]: row for row in csv.DictReader(f)}


def mark(value):
    value = (value or "").strip().upper()
    return value if value in ("O", "X") else None


def ratio(hit, total):
    return f"{hit}/{total} ({hit / total:.0%})" if total else "0/0 (-)"


def score(eval_rows, key_rows):
    marked = {qid: mark(row.get(MARK)) for qid, row in eval_rows.items()}
    missing = [qid for qid in marked if qid not in key_rows]
    if missing:
        raise SystemExit(f"키에 없는 id: {', '.join(missing[:5])}")
    out = {"marked": sum(1 for m in marked.values() if m), "rows": len(marked)}

    for mode in ("off", "review"):
        final = [marked[q] for q, k in key_rows.items() if k["모드"] == mode and k["최종"] == "Y" and marked.get(q)]
        out[f"{mode}_final_o"] = (sum(1 for m in final if m == "O"), len(final))

    agree = both_o = both_x = review_o_human_x = review_x_human_o = 0
    for qid, key in key_rows.items():
        human = marked.get(qid)
        verdict = key["검토_판단"]
        if human is None or verdict not in ("O", "X"):
            continue
        if human == verdict:
            agree += 1
        if verdict == "O" and human == "O":
            both_o += 1
        elif verdict == "X" and human == "X":
            both_x += 1
        elif verdict == "O":
            review_o_human_x += 1
        else:
            review_x_human_o += 1
    out["agreement"] = (agree, both_o + both_x + review_o_human_x + review_x_human_o)
    out["confusion"] = {"검토O·사람O": both_o, "검토O·사람X": review_o_human_x,
                        "검토X·사람O": review_x_human_o, "검토X·사람X": both_x}

    dropped = [marked[q] for q, k in key_rows.items() if k["모드"] == "review" and k["최종"] == "N" and marked.get(q)]
    out["review_dropped_o"] = (sum(1 for m in dropped if m == "O"), len(dropped))
    return out


def main(argv):
    if len(argv) != 3:
        raise SystemExit(__doc__)
    result = score(read(argv[1]), read(argv[2]))
    print(f"표시한 행: {result['marked']}/{result['rows']}")
    print(f"검토 없음 최종 질문 O 비율: {ratio(*result['off_final_o'])}")
    print(f"검토 있음 최종 질문 O 비율: {ratio(*result['review_final_o'])}")
    print(f"검토 판단과 사람 판단 일치율: {ratio(*result['agreement'])}")
    print("  " + ", ".join(f"{k} {v}" for k, v in result["confusion"].items()))
    print(f"검토가 고르지 않은 후보 중 사람이 O 로 본 비율: {ratio(*result['review_dropped_o'])}")


if __name__ == "__main__":
    main(sys.argv)
