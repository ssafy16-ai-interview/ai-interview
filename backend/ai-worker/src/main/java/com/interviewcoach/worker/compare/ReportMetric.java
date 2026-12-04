package com.interviewcoach.worker.compare;

import java.util.List;
import java.util.Objects;

/**
 * report_metrics 한 줄(V1 E5). DB 제약을 생성 시점에 그대로 지킨다.
 * <ul>
 *   <li>MEASURED 면 value 가 있고, 아니면 value 가 null 이고 사유가 1개 이상이다(ck_e5_6).</li>
 *   <li>분자·분모는 둘 다 있거나 둘 다 없고, 분모는 0보다 크다(ck_e5_7, ck_e5_8).</li>
 * </ul>
 */
public record ReportMetric(String metricKey, String definitionVersion, Status status, Double value,
                           Double numerator, Double denominator, int validDurationMs, List<String> reasonCodes) {

    public enum Status { MEASURED, NOT_MEASURABLE, FAILED }

    public ReportMetric {
        Objects.requireNonNull(metricKey, "metricKey");
        Objects.requireNonNull(status, "status");
        reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
        if (status == Status.MEASURED && value == null) {
            throw new IllegalArgumentException("MEASURED 인데 value 가 없다: " + metricKey);
        }
        if (status != Status.MEASURED && (value != null || reasonCodes.isEmpty())) {
            throw new IllegalArgumentException("측정 불가는 value 없이 사유가 있어야 한다: " + metricKey);
        }
        if ((numerator == null) != (denominator == null) || (denominator != null && denominator <= 0)) {
            throw new IllegalArgumentException("분자·분모가 맞지 않는다: " + metricKey);
        }
        if (validDurationMs < 0) {
            throw new IllegalArgumentException("유효 시간이 음수다: " + metricKey);
        }
    }

    /** 비교기 입력. 측정 불가면 value 가 null 로 넘어가 MEASUREMENT_MISSING 이 된다. */
    public MetricObservation toObservation() {
        return new MetricObservation(metricKey, definitionVersion, value, validDurationMs);
    }
}
