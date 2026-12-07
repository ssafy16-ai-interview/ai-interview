package com.interviewcoach.api.analysis;

import java.util.UUID;
import tools.jackson.databind.JsonNode;

@FunctionalInterface
public interface AnalysisResultHandler {
    // Return only when result handling has succeeded. The listener ACKs after this method returns.
    void handle(EvaluationResult result, String payloadHash);

    record EvaluationResult(UUID eventId, UUID jobId, UUID roundId, int inputRevision, int attempt,
                            long leaseToken, Outcome outcome) {
    }

    sealed interface Outcome permits Success, Failure {
    }

    record Success(String model, String promptVersion, String rubricVersion, JsonNode feedback) implements Outcome {
    }

    record Failure(String code, boolean retryable) implements Outcome {
    }
}
