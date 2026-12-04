package com.interviewcoach.worker.compare;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * COMPARE-01: 이전 피드백(기준) 대비 이번 라운드 지표를 비교한다. 결과는 feedback_comparisons 한 줄이 된다.
 * <ul>
 *   <li>정의 버전이 다르면 비교하지 않는다(평가 기준 0절 "기준이 바뀐 결과끼리는 비교하지 않는다").</li>
 *   <li>측정 불가·유효 관측 시간 부족은 "비슷함"이 아니라 비교 불가다(POL-20).</li>
 *   <li>임계값이 검증되기 전에는 방향을 판정하지 않고 PENDING_CRITERIA 로 둔다.</li>
 * </ul>
 */
public final class FeedbackComparator {

    public enum Result { IMPROVED, SIMILAR, NEEDS_PRACTICE, NOT_COMPARABLE, PENDING_CRITERIA }

    /** feedback_comparisons.reason_codes 에 들어가는 값. */
    public enum Reason {
        MEASUREMENT_MISSING, BASELINE_MISSING, DEFINITION_CHANGED, INSUFFICIENT_OBSERVATION,
        DESCRIPTIVE_METRIC, CRITERIA_UNVALIDATED
    }

    public record Comparison(String metricKey, boolean comparable, Double value, int validDurationMs,
                             Double delta, Result result, List<Reason> reasons) {
    }

    private FeedbackComparator() {
    }

    public static Comparison compare(MetricDefinition def, MetricObservation baseline, MetricObservation current) {
        Objects.requireNonNull(def, "def");
        Objects.requireNonNull(current, "current");
        if (!def.metricKey().equals(current.metricKey())) {
            throw new IllegalArgumentException("지표가 다르다: " + def.metricKey() + " vs " + current.metricKey());
        }
        List<Reason> reasons = new ArrayList<>();
        if (current.value() == null) {
            reasons.add(Reason.MEASUREMENT_MISSING);
        }
        if (baseline == null || baseline.value() == null) {
            reasons.add(Reason.BASELINE_MISSING);
        }
        if (!def.definitionVersion().equals(current.definitionVersion())
            || (baseline != null && !def.definitionVersion().equals(baseline.definitionVersion()))) {
            reasons.add(Reason.DEFINITION_CHANGED);
        }
        if (def.direction() == MetricDefinition.Direction.DESCRIPTIVE) {
            reasons.add(Reason.DESCRIPTIVE_METRIC);
        }
        if (!reasons.isEmpty()) {
            return notComparable(current, Result.NOT_COMPARABLE, reasons);
        }
        if (!def.hasCriteria()) {
            return notComparable(current, Result.PENDING_CRITERIA, List.of(Reason.CRITERIA_UNVALIDATED));
        }
        if (current.validDurationMs() < def.minValidDurationMs() || baseline.validDurationMs() < def.minValidDurationMs()) {
            return notComparable(current, Result.NOT_COMPARABLE, List.of(Reason.INSUFFICIENT_OBSERVATION));
        }

        double base = baseline.value();
        double delta = current.value() - base;
        boolean bigEnough = Math.abs(delta) >= def.minAbsChange()
            && (base == 0.0 || Math.abs(delta) >= def.minRelativeChange() * Math.abs(base));
        Result result;
        if (!bigEnough) {
            result = Result.SIMILAR;
        } else {
            boolean better = def.direction() == MetricDefinition.Direction.LOWER_BETTER ? delta < 0 : delta > 0;
            result = better ? Result.IMPROVED : Result.NEEDS_PRACTICE;
        }
        return new Comparison(current.metricKey(), true, current.value(), current.validDurationMs(),
            round(delta), result, List.of());
    }

    private static Comparison notComparable(MetricObservation current, Result result, List<Reason> reasons) {
        return new Comparison(current.metricKey(), false, current.value(), current.validDurationMs(), null, result,
            List.copyOf(reasons));
    }

    private static double round(double v) {
        return Math.round(v * 1_000_000) / 1_000_000.0;
    }
}
