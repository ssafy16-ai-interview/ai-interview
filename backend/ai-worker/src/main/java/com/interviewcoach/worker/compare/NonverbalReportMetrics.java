package com.interviewcoach.worker.compare;

import java.util.ArrayList;
import java.util.List;

/**
 * vision ObservationBatch(events·quality) → 비언어 report_metrics 줄.
 * <p>
 * 분모는 녹화 전체 시간이 아니라 그 지표의 유효 관측 시간(quality.valid_intervals 합)이다.
 * 얼굴을 못 찾은 구간을 분모에 넣으면 행동이 적게 보이기 때문이다(POL-20: 관측 못 함 ≠ 0).
 * 분자는 그 지표의 이벤트 전부다. vision 은 관측한 프레임에서만 이벤트를 만들기 때문이다.
 * 유효 구간은 지표마다 다르다(vision build_quality): 손 지표(HAND_NEAR_FACE·HAIR_TOUCH·GLASSES_TOUCH)는
 * 손 가림 프레임도 유효로 보고, 얼굴 지표는 뺀다. 그래서 손 지표의 분모가 가림 시간만큼 줄지 않는다.
 */
public final class NonverbalReportMetrics {

    public static final String VERSION = "nonverbal-v1";
    static final String NO_VALID_INTERVAL = "NO_VALID_INTERVAL";

    /** ObservationBatch.events 한 개에서 필요한 값. */
    public record Event(String metricKey, int startMs, int endMs) {
    }

    /** ObservationBatch.quality 한 개. intervals 는 [시작, 끝) ms 쌍. */
    public record Quality(String metricKey, List<int[]> validIntervals, List<String> qualityFlags) {
    }

    private NonverbalReportMetrics() {
    }

    public static List<ReportMetric> of(List<Event> events, List<Quality> quality) {
        List<ReportMetric> rows = new ArrayList<>();
        for (Quality q : quality) {
            int validMs = validMs(q.validIntervals());
            if (validMs <= 0) {
                List<String> reasons = q.qualityFlags() == null || q.qualityFlags().isEmpty()
                    ? List.of(NO_VALID_INTERVAL) : q.qualityFlags();
                rows.add(new ReportMetric(q.metricKey(), VERSION, ReportMetric.Status.NOT_MEASURABLE, null, null,
                    null, 0, reasons));
                continue;
            }
            long count = events.stream()
                .filter(e -> e.metricKey().equals(q.metricKey()))
                .count();
            double minutes = validMs / 60000.0;
            double value = Math.round(count / minutes * 100) / 100.0;
            rows.add(new ReportMetric(q.metricKey(), VERSION, ReportMetric.Status.MEASURED, value, (double) count,
                minutes, validMs, q.qualityFlags()));
        }
        return rows;
    }

    /** 겹친 구간은 합쳐서 센다. 두 번 세면 분모가 커져 빈도가 낮게 나온다. */
    static int validMs(List<int[]> intervals) {
        if (intervals == null) {
            return 0;
        }
        List<int[]> sorted = intervals.stream().filter(iv -> iv[1] > iv[0])
            .sorted(java.util.Comparator.comparingInt(iv -> iv[0])).toList();
        int sum = 0;
        int coveredTo = Integer.MIN_VALUE;
        for (int[] iv : sorted) {
            int from = Math.max(iv[0], coveredTo);
            if (iv[1] > from) {
                sum += iv[1] - from;
            }
            coveredTo = Math.max(coveredTo, iv[1]);
        }
        return sum;
    }
}
