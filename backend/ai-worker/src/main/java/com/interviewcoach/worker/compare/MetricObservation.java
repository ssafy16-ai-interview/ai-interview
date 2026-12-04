package com.interviewcoach.worker.compare;

/**
 * 보고서 한 판의 지표 값(report_metrics). value 가 null 이면 측정 불가(분모 0·미관측)다. 0 과 다르다(POL-20).
 */
public record MetricObservation(String metricKey, String definitionVersion, Double value, int validDurationMs) {
}
