package com.interviewcoach.worker.compare;

import com.interviewcoach.worker.feedback.SpeechMetrics;

import java.util.List;

/**
 * AI-03 말하기 지표 → report_metrics 줄. 비언어 지표는 vision 의 ObservationBatch 에서 온다.
 * <p>
 * 지표 이름 [임시]: 계약(contracts MetricKey)에는 아직 비언어 지표만 있다. 아래 세 이름은
 * metric_definitions 에 넣기 전에 팀이 정해야 한다(HANDOFF 참고).
 */
public final class SpeechReportMetrics {

    public static final String SPEECH_RATE = "SPEECH_RATE";       // 음절/분, DESCRIPTIVE(빠름·느림 둘 다 문제)
    public static final String FILLER_RATE = "FILLER_RATE";       // 군말/분, LOWER_BETTER
    public static final String LONG_SILENCE = "LONG_SILENCE";     // 3초 이상 침묵/분, LOWER_BETTER
    public static final String VERSION = "speech-v1";
    static final String NO_SPEECH = "NO_SPEECH";

    private SpeechReportMetrics() {
    }

    public static List<ReportMetric> of(SpeechMetrics m) {
        int ms = m.speakingMs();
        if (ms <= 0) {
            // 발화가 없으면 0 이 아니라 측정 불가(POL-20)
            return List.of(missing(SPEECH_RATE), missing(FILLER_RATE), missing(LONG_SILENCE));
        }
        double minutes = ms / 60000.0;
        return List.of(
            perMinute(SPEECH_RATE, m.syllableCount(), minutes, ms),
            perMinute(FILLER_RATE, m.fillerCount(), minutes, ms),
            perMinute(LONG_SILENCE, m.longSilences().size(), minutes, ms));
    }

    private static ReportMetric perMinute(String key, int count, double minutes, int ms) {
        double value = Math.round(count / minutes * 10) / 10.0;
        return new ReportMetric(key, VERSION, ReportMetric.Status.MEASURED, value, (double) count, minutes, ms,
            List.of());
    }

    private static ReportMetric missing(String key) {
        return new ReportMetric(key, VERSION, ReportMetric.Status.NOT_MEASURABLE, null, null, null, 0,
            List.of(NO_SPEECH));
    }
}
