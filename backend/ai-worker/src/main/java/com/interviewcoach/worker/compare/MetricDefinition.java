package com.interviewcoach.worker.compare;

/**
 * metric_definitions 한 줄. 검증 전에는 minValidDurationMs·임계값이 null 이다(그때 비교 결과는 PENDING_CRITERIA).
 *
 * @param minAbsChange      "비슷함"을 넘는 최소 절대 변화(지표 단위)
 * @param minRelativeChange "비슷함"을 넘는 최소 상대 변화(기준값 대비 비율, 0.2 = 20%)
 */
public record MetricDefinition(String metricKey, String definitionVersion, Direction direction,
                               Integer minValidDurationMs, Double minAbsChange, Double minRelativeChange,
                               boolean validated) {

    public enum Direction { LOWER_BETTER, HIGHER_BETTER, DESCRIPTIVE }

    public boolean hasCriteria() {
        return validated && minValidDurationMs != null && minAbsChange != null && minRelativeChange != null;
    }
}
