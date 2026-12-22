package com.interviewcoach.api.vision;

import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class NonverbalEvidence {
    public record Scene(String source_type, int start_ms, int end_ms) {}

    private final NonverbalReportMapper observations;

    NonverbalEvidence(NonverbalReportMapper observations) {
        this.observations = observations;
    }

    /** 지표별 첫 감지 구간. 카드 문구가 바뀌어도 지표로 찾으므로 옛 보고서와 새 보고서 모두에 붙는다. */
    public Map<String, Scene> scenesByMetric(String round, int revision) {
        Map<String, Scene> scenes = new HashMap<>();
        for (var event : observations.firstEvents(round, revision)) {
            scenes.put(event.metricKey(), new Scene("BEHAVIOR", event.startMs(), event.endMs()));
        }
        return scenes;
    }

    /** 카드를 만들 만큼 관측했는지. 보고서 지표 값(C-52)도 카드와 같은 기준으로 「측정 안 됨」을 정한다. */
    public static boolean observedEnough(double coverage) {
        return coverage >= NonverbalCards.MIN_COVERAGE;
    }

    /** 카드의 지표. metric_id 없이 저장된 옛 카드는 문장 앞부분으로 찾는다. */
    public static String metricOf(String metricKey, String observation) {
        return metricKey != null ? metricKey : NonverbalCards.legacyMetricKey(observation);
    }
}
