package com.interviewcoach.worker.compare;

import com.interviewcoach.worker.compare.NonverbalReportMetrics.Event;
import com.interviewcoach.worker.compare.NonverbalReportMetrics.Quality;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NonverbalReportMetricsTest {

    @Test
    void ratePerValidMinuteCountsAllEventsOfThatKey() {
        // 3분 녹화 중 유효 관측은 0~60초, 120~180초(2분). 손이 얼굴을 가린 구간(90초)의 이벤트도 센다
        var q = new Quality("HAND_NEAR_FACE", List.of(new int[] {0, 60_000}, new int[] {120_000, 180_000}),
            List.of("FACE_NOT_DETECTED"));
        var events = List.of(new Event("HAND_NEAR_FACE", 10_000, 12_000), new Event("HAND_NEAR_FACE", 90_000, 91_000),
            new Event("HAND_NEAR_FACE", 130_000, 131_000), new Event("GAZE_AWAY", 20_000, 21_000));
        ReportMetric row = NonverbalReportMetrics.of(events, List.of(q)).get(0);
        assertThat(row.status()).isEqualTo(ReportMetric.Status.MEASURED);
        assertThat(row.numerator()).isEqualTo(3.0);
        assertThat(row.denominator()).isEqualTo(2.0);
        assertThat(row.value()).isEqualTo(1.5); // 녹화 전체 3분으로 나눴다면 1.0 으로 낮게 나온다
        assertThat(row.validDurationMs()).isEqualTo(120_000);
        assertThat(row.reasonCodes()).containsExactly("FACE_NOT_DETECTED");
    }

    @Test
    void noValidIntervalIsNotMeasurableWithFlagsAsReasons() {
        var rows = NonverbalReportMetrics.of(List.of(), List.of(
            new Quality("GAZE_AWAY", List.of(), List.of("FACE_NOT_DETECTED")),
            new Quality("BODY_SWAY", List.of(), List.of())));
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.status()).isEqualTo(ReportMetric.Status.NOT_MEASURABLE);
            assertThat(r.value()).isNull();
        });
        assertThat(rows.get(0).reasonCodes()).containsExactly("FACE_NOT_DETECTED");
        assertThat(rows.get(1).reasonCodes()).containsExactly(NonverbalReportMetrics.NO_VALID_INTERVAL);
    }

    @Test
    void zeroEventsWithObservationIsMeasuredZero() {
        // 관측했는데 행동이 없었으면 0 이 맞다(관측 못 함과 구분)
        ReportMetric row = NonverbalReportMetrics.of(List.of(),
            List.of(new Quality("HAIR_TOUCH", List.<int[]>of(new int[] {0, 60_000}), List.of()))).get(0);
        assertThat(row.status()).isEqualTo(ReportMetric.Status.MEASURED);
        assertThat(row.value()).isEqualTo(0.0);
    }

    /** 코드 리뷰 12-06: 겹친 유효 구간을 두 번 세면 빈도가 낮게 나온다 */
    @Test
    void overlappingValidIntervalsAreMerged() {
        assertThat(NonverbalReportMetrics.validMs(List.of(new int[]{0, 60_000}, new int[]{0, 60_000}))).isEqualTo(60_000);
        assertThat(NonverbalReportMetrics.validMs(List.of(new int[]{30_000, 50_000}, new int[]{0, 40_000}))).isEqualTo(50_000);
        assertThat(NonverbalReportMetrics.validMs(null)).isZero();
    }
}
