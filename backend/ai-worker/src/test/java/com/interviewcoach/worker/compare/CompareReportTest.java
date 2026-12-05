package com.interviewcoach.worker.compare;

import com.interviewcoach.worker.compare.FeedbackComparator.Reason;
import com.interviewcoach.worker.compare.FeedbackComparator.Result;
import com.interviewcoach.worker.compare.MetricDefinition.Direction;
import com.interviewcoach.worker.compare.NonverbalReportMetrics.Event;
import com.interviewcoach.worker.compare.NonverbalReportMetrics.Quality;
import com.interviewcoach.worker.feedback.SpeechMetrics;
import com.interviewcoach.worker.feedback.TranscriptSpan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompareReportTest {

    static final List<MetricDefinition> DEFS = List.of(
        new MetricDefinition(SpeechReportMetrics.SPEECH_RATE, SpeechReportMetrics.VERSION, Direction.DESCRIPTIVE,
            null, null, null, false),
        new MetricDefinition(SpeechReportMetrics.FILLER_RATE, SpeechReportMetrics.VERSION, Direction.LOWER_BETTER,
            30_000, 0.5, 0.2, true),
        new MetricDefinition(SpeechReportMetrics.LONG_SILENCE, SpeechReportMetrics.VERSION, Direction.LOWER_BETTER,
            null, null, null, false),
        new MetricDefinition("HAND_NEAR_FACE", NonverbalReportMetrics.VERSION, Direction.LOWER_BETTER,
            60_000, 0.5, 0.2, true));

    static List<ReportMetric> report(String answer, int handEvents) {
        List<ReportMetric> rows = new ArrayList<>(SpeechReportMetrics.of(
            SpeechMetrics.of(List.of(new TranscriptSpan("s1", 0, 60_000, answer)))));
        List<Event> events = new ArrayList<>();
        for (int i = 0; i < handEvents; i++) {
            events.add(new Event("HAND_NEAR_FACE", i * 10_000, i * 10_000 + 1_000));
        }
        rows.addAll(NonverbalReportMetrics.of(events,
            List.of(new Quality("HAND_NEAR_FACE", List.<int[]>of(new int[] {0, 120_000}), List.of()))));
        return rows;
    }

    @Test
    void everyCurrentMetricGetsOneResultInOrder() {
        var before = report("음 어 음 어 그래서 음 했습니다", 6);
        var now = report("그래서 제가 직접 했습니다", 1);
        var results = FeedbackComparator.compareReport(DEFS, before, now);

        assertThat(results).extracting(FeedbackComparator.Comparison::metricKey).containsExactly(
            SpeechReportMetrics.SPEECH_RATE, SpeechReportMetrics.FILLER_RATE, SpeechReportMetrics.LONG_SILENCE,
            "HAND_NEAR_FACE");
        assertThat(results).extracting(FeedbackComparator.Comparison::result).containsExactly(
            Result.NOT_COMPARABLE, Result.IMPROVED, Result.PENDING_CRITERIA, Result.IMPROVED);
        assertThat(results.get(0).reasons()).containsExactly(Reason.DESCRIPTIVE_METRIC);
    }

    @Test
    void firstReportHasNoBaseline() {
        var results = FeedbackComparator.compareReport(DEFS, null, report("그래서 했습니다", 2));
        assertThat(results).allSatisfy(c -> {
            assertThat(c.comparable()).isFalse();
            assertThat(c.reasons()).contains(Reason.BASELINE_MISSING);
        });
    }

    @Test
    void unknownDefinitionFailsLoudly() {
        var rows = List.of(new ReportMetric("NEW_METRIC", "v9", ReportMetric.Status.MEASURED, 1.0, null, null,
            60_000, List.of()));
        assertThatThrownBy(() -> FeedbackComparator.compareReport(DEFS, null, rows))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("NEW_METRIC@v9");
    }
}
