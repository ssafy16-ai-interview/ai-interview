package com.interviewcoach.api.vision;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class NonverbalEvidence {
    public record Scene(String source_type, int start_ms, int end_ms) {}

    private final NonverbalReportMapper observations;

    NonverbalEvidence(NonverbalReportMapper observations) {
        this.observations = observations;
    }

    public Map<String, Scene> scenesByObservation(String round, int revision) {
        var events = observations.firstEvents(round, revision).stream()
            .collect(Collectors.toMap(NonverbalReportMapper.FirstEvent::metricKey, Function.identity()));
        Map<String, Scene> scenes = new HashMap<>();
        // Older immutable cards don't have a metric id. Match the same version's exact observation within this round.
        for (var card : NonverbalCards.from(observations.stats(round, revision))) {
            var event = events.get(card.metricKey());
            if (event != null) scenes.put(card.observation(), new Scene("BEHAVIOR", event.startMs(), event.endMs()));
        }
        return scenes;
    }
}
