package com.interviewcoach.worker.compare;

import com.interviewcoach.worker.compare.FeedbackComparator.Reason;
import com.interviewcoach.worker.compare.FeedbackComparator.Result;
import com.interviewcoach.worker.compare.MetricDefinition.Direction;
import com.interviewcoach.worker.feedback.SpeechMetrics;
import com.interviewcoach.worker.feedback.TranscriptSpan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpeechReportMetricsTest {

    static Map<String, ReportMetric> rows(List<TranscriptSpan> spans) {
        return SpeechReportMetrics.of(SpeechMetrics.of(spans)).stream()
            .collect(Collectors.toMap(ReportMetric::metricKey, Function.identity()));
    }

    @Test
    void perMinuteRowsKeepNumeratorAndDenominator() {
        // 60초 발화, 군말 2개, 구간 사이 4초 침묵 1번
        var r = rows(List.of(
            new TranscriptSpan("s1", 0, 30_000, "음 저는 팀장이었습니다"),
            new TranscriptSpan("s2", 34_000, 64_000, "어 결과를 냈습니다")));
        ReportMetric filler = r.get(SpeechReportMetrics.FILLER_RATE);
        assertThat(filler.status()).isEqualTo(ReportMetric.Status.MEASURED);
        assertThat(filler.numerator()).isEqualTo(2.0);
        assertThat(filler.denominator()).isEqualTo(1.0);
        assertThat(filler.value()).isEqualTo(2.0);
        assertThat(filler.validDurationMs()).isEqualTo(60_000);
        assertThat(r.get(SpeechReportMetrics.LONG_SILENCE).value()).isEqualTo(1.0);
        assertThat(r.get(SpeechReportMetrics.SPEECH_RATE).numerator()).isEqualTo(18.0);
    }

    @Test
    void noSpeechIsNotMeasurableNotZero() {
        var r = rows(List.of());
        assertThat(r).hasSize(3);
        r.values().forEach(m -> {
            assertThat(m.status()).isEqualTo(ReportMetric.Status.NOT_MEASURABLE);
            assertThat(m.value()).isNull();
            assertThat(m.reasonCodes()).containsExactly(SpeechReportMetrics.NO_SPEECH);
        });
        // 비교기로 넘기면 0 과 비교하지 않고 측정 없음으로 끝난다
        var def = new MetricDefinition(SpeechReportMetrics.FILLER_RATE, SpeechReportMetrics.VERSION,
            Direction.LOWER_BETTER, 30_000, 0.5, 0.2, true);
        var prev = new MetricObservation(SpeechReportMetrics.FILLER_RATE, SpeechReportMetrics.VERSION, 3.0, 60_000);
        var c = FeedbackComparator.compare(def, prev, r.get(SpeechReportMetrics.FILLER_RATE).toObservation());
        assertThat(c.result()).isEqualTo(Result.NOT_COMPARABLE);
        assertThat(c.reasons()).contains(Reason.MEASUREMENT_MISSING);
    }

    @Test
    void twoSessionsCompareThroughReportRows() {
        var before = rows(List.of(new TranscriptSpan("a1", 0, 60_000, "음 어 음 어 그래서 음 했습니다")));
        var after = rows(List.of(new TranscriptSpan("b1", 0, 60_000, "그래서 제가 직접 했습니다")));
        var validated = new MetricDefinition(SpeechReportMetrics.FILLER_RATE, SpeechReportMetrics.VERSION,
            Direction.LOWER_BETTER, 30_000, 0.5, 0.2, true);
        var c = FeedbackComparator.compare(validated, before.get(SpeechReportMetrics.FILLER_RATE).toObservation(),
            after.get(SpeechReportMetrics.FILLER_RATE).toObservation());
        assertThat(c.result()).isEqualTo(Result.IMPROVED);

        // 기준이 검증 전이면 방향을 말하지 않는다
        var unvalidated = new MetricDefinition(SpeechReportMetrics.FILLER_RATE, SpeechReportMetrics.VERSION,
            Direction.LOWER_BETTER, null, null, null, false);
        assertThat(FeedbackComparator.compare(unvalidated, before.get(SpeechReportMetrics.FILLER_RATE).toObservation(),
            after.get(SpeechReportMetrics.FILLER_RATE).toObservation()).result()).isEqualTo(Result.PENDING_CRITERIA);
    }

    @Test
    void reportMetricEnforcesDbConstraints() {
        assertThatThrownBy(() -> new ReportMetric("X", "v", ReportMetric.Status.MEASURED, null, null, null, 0, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReportMetric("X", "v", ReportMetric.Status.NOT_MEASURABLE, null, null, null, 0,
            List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReportMetric("X", "v", ReportMetric.Status.MEASURED, 1.0, 1.0, 0.0, 0, null))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
