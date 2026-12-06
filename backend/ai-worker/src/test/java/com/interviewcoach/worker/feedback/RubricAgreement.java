package com.interviewcoach.worker.feedback;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 평가 기준 E(기준 검증 절차)의 일치도 계산. 사람끼리, 사람과 LLM, LLM 반복 사이를 같은 방법으로 잰다.
 * 한 칸 = (답변 ID, 평가 항목). 판정값 4개(MET·PARTIAL·UNMET·UNDETERMINED)를 서로 다른 범주로 본다.
 */
final class RubricAgreement {

    record Cell(String answerId, RubricKey key) {
    }

    private RubricAgreement() {
    }

    /** 두 채점에 모두 있는 칸만 짝지어 (a 판정, b 판정) 목록으로 만든다. */
    static List<Verdict[]> pairs(Map<Cell, Verdict> a, Map<Cell, Verdict> b, RubricKey key) {
        List<Verdict[]> out = new ArrayList<>();
        a.forEach((cell, va) -> {
            Verdict vb = b.get(cell);
            if ((key == null || cell.key() == key) && vb != null) {
                out.add(new Verdict[]{va, vb});
            }
        });
        return out;
    }

    static Double percentAgreement(List<Verdict[]> pairs) {
        if (pairs.isEmpty()) {
            return null;
        }
        return pairs.stream().filter(p -> p[0] == p[1]).count() / (double) pairs.size();
    }

    /**
     * Cohen's kappa = (관측 일치 − 우연 일치) / (1 − 우연 일치). 우연 일치가 1이면(둘 다 한 범주만 씀) 정의되지 않아 null.
     */
    static Double cohenKappa(List<Verdict[]> pairs) {
        if (pairs.isEmpty()) {
            return null;
        }
        int n = pairs.size();
        Map<Verdict, Integer> ca = new EnumMap<>(Verdict.class);
        Map<Verdict, Integer> cb = new EnumMap<>(Verdict.class);
        int same = 0;
        for (Verdict[] p : pairs) {
            ca.merge(p[0], 1, Integer::sum);
            cb.merge(p[1], 1, Integer::sum);
            same += p[0] == p[1] ? 1 : 0;
        }
        double po = same / (double) n;
        double pe = 0;
        for (Verdict v : Verdict.values()) {
            pe += (ca.getOrDefault(v, 0) / (double) n) * (cb.getOrDefault(v, 0) / (double) n);
        }
        return pe >= 1.0 ? null : (po - pe) / (1 - pe);
    }

    /** 같은 답변을 여러 번 채점했을 때 모든 회차가 같은 판정을 낸 칸의 비율. */
    static Double selfConsistency(List<Map<Cell, Verdict>> runs, RubricKey key) {
        if (runs.isEmpty()) {
            return null;
        }
        int total = 0;
        int stable = 0;
        for (Map.Entry<Cell, Verdict> e : runs.get(0).entrySet()) {
            if (key != null && e.getKey().key() != key) {
                continue;
            }
            total++;
            Verdict first = e.getValue();
            stable += runs.stream().allMatch(r -> first == r.get(e.getKey())) ? 1 : 0;
        }
        return total == 0 ? null : stable / (double) total;
    }

    /** 칸마다 가장 많이 나온 판정. 동률이면 UNDETERMINED 로 둔다(흔들리는 칸을 확정하지 않는다). */
    static Map<Cell, Verdict> majority(List<Map<Cell, Verdict>> runs) {
        Map<Cell, Map<Verdict, Integer>> votes = new HashMap<>();
        for (Map<Cell, Verdict> run : runs) {
            run.forEach((cell, v) -> votes.computeIfAbsent(cell, c -> new EnumMap<>(Verdict.class)).merge(v, 1, Integer::sum));
        }
        Map<Cell, Verdict> out = new HashMap<>();
        votes.forEach((cell, count) -> {
            int best = count.values().stream().max(Integer::compare).orElse(0);
            List<Verdict> top = count.entrySet().stream().filter(e -> e.getValue() == best).map(Map.Entry::getKey).toList();
            out.put(cell, top.size() == 1 ? top.get(0) : Verdict.UNDETERMINED);
        });
        return out;
    }

    /** 두 사람 판정이 같은 칸만 남긴다(사람 합의 정답). */
    static Map<Cell, Verdict> consensus(Map<Cell, Verdict> a, Map<Cell, Verdict> b) {
        Map<Cell, Verdict> out = new HashMap<>();
        a.forEach((cell, v) -> {
            if (Objects.equals(v, b.get(cell))) {
                out.put(cell, v);
            }
        });
        return out;
    }
}
