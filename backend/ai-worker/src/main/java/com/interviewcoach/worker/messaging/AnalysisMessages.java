package com.interviewcoach.worker.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.interviewcoach.worker.feedback.LanguageFeedback;
import com.interviewcoach.worker.feedback.RubricKey;
import com.interviewcoach.worker.feedback.SpeechMetrics;
import com.interviewcoach.worker.feedback.TranscriptSpan;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * contracts/events/analysis-job·analysis-result(schema_version 1) 의 Java 모양. 원본은 JSON 스키마이고
 * AnalysisMessagesTest 가 직렬화 결과를 그 스키마로 검증한다. backend/common 이 생기면 그쪽으로 옮길 후보.
 */
public final class AnalysisMessages {

    public static final int SCHEMA_VERSION = 1;
    public static final String LLM_EVALUATE = "LLM_EVALUATE";

    private AnalysisMessages() {
    }

    /** api → worker. 받은 값 중 job_id·round_id·stage·input_revision·attempt·lease_token 은 결과에 그대로 돌려준다. */
    public record AnalysisJob(
        @JsonProperty("schema_version") int schemaVersion,
        @JsonProperty("event_id") String eventId,
        @JsonProperty("job_id") String jobId,
        @JsonProperty("round_id") String roundId,
        String stage,
        @JsonProperty("input_revision") int inputRevision,
        int attempt,
        @JsonProperty("lease_token") long leaseToken,
        @JsonProperty("payload_ref") Map<String, Object> payloadRef) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AnalysisResult(
        @JsonProperty("schema_version") int schemaVersion,
        @JsonProperty("event_id") String eventId,
        @JsonProperty("job_id") String jobId,
        @JsonProperty("round_id") String roundId,
        String stage,
        @JsonProperty("input_revision") int inputRevision,
        int attempt,
        @JsonProperty("lease_token") long leaseToken,
        String status,
        Error error,
        String model,
        @JsonProperty("prompt_version") String promptVersion,
        @JsonProperty("rubric_version") String rubricVersion,
        LlmEvaluation result) {
    }

    public record Error(String code, boolean retryable) {
    }

    public record LlmEvaluation(
        String summary,
        List<String> strengths,
        List<Item> items,
        @JsonProperty("followup_candidates") List<FollowupCandidate> followupCandidates,
        List<Rubric> rubric,
        @JsonProperty("speech_metrics") Speech speechMetrics) {
    }

    public record Item(String category, String observation, String explanation, String suggestion,
                       @JsonProperty("source_span_ids") List<String> sourceSpanIds,
                       @JsonProperty("source_event_ids") List<String> sourceEventIds) {
    }

    public record FollowupCandidate(String text, String rationale,
                                    @JsonProperty("source_span_ids") List<String> sourceSpanIds) {
    }

    public record Rubric(String key, String verdict, @JsonProperty("source_span_ids") List<String> sourceSpanIds,
                         String reason) {
    }

    public record Speech(@JsonProperty("speaking_ms") int speakingMs,
                         @JsonProperty("syllables_per_min") Double syllablesPerMin,
                         @JsonProperty("fillers_per_min") Double fillersPerMin,
                         @JsonProperty("filler_count") int fillerCount,
                         @JsonProperty("syllable_count") int syllableCount,
                         @JsonProperty("long_silences_ms") List<int[]> longSilencesMs) {
    }

    /** 검증을 마친 언어 피드백 → 성공 결과. 카드는 말하기 카드(VERBAL)이고 순서가 우선순위다. */
    public static AnalysisResult succeeded(AnalysisJob job, LanguageFeedback f) {
        requireLlmJob(job);
        List<Item> items = f.cards().stream()
            .map(c -> new Item("VERBAL", c.observation(), c.explanation(), c.suggestion(),
                c.evidence().stream().map(TranscriptSpan::id).toList(), List.of()))
            .toList();
        List<FollowupCandidate> followups = f.followup() == null ? List.of() : List.of(new FollowupCandidate(
            f.followup().text(), f.followup().rationale(), evidenceOf(f, f.followup().target())));
        List<Rubric> rubric = f.rubric().stream()
            .map(r -> new Rubric(r.key().name(), r.verdict().name(), r.evidenceSpanIds(), r.reason()))
            .toList();
        SpeechMetrics m = f.metrics();
        Speech speech = m == null ? null : new Speech(m.speakingMs(), m.syllablesPerMin(), m.fillersPerMin(),
            m.fillerCount(), m.syllableCount(), m.longSilences());
        return new AnalysisResult(SCHEMA_VERSION, UUID.randomUUID().toString(), job.jobId(), job.roundId(),
            job.stage(), job.inputRevision(), job.attempt(), job.leaseToken(), "SUCCEEDED", null, f.model(),
            f.promptVersion(), f.rubricVersion(),
            new LlmEvaluation(f.summary(), f.strengths(), items, followups, rubric, speech));
    }

    /** retryable=true 이면 api 가 자동 재시도 한도(2회) 안에서 다시 보낸다. */
    public static AnalysisResult failed(AnalysisJob job, String code, boolean retryable) {
        return new AnalysisResult(SCHEMA_VERSION, UUID.randomUUID().toString(), job.jobId(), job.roundId(),
            job.stage(), job.inputRevision(), job.attempt(), job.leaseToken(), "FAILED",
            new Error(code, retryable), null, null, null, null);
    }

    private static List<String> evidenceOf(LanguageFeedback f, RubricKey target) {
        return f.rubric().stream().filter(r -> r.key() == target).findFirst()
            .map(LanguageFeedback.RubricResult::evidenceSpanIds).orElse(List.of());
    }

    private static void requireLlmJob(AnalysisJob job) {
        if (job.schemaVersion() != SCHEMA_VERSION || !LLM_EVALUATE.equals(job.stage())) {
            throw new IllegalArgumentException("LLM_EVALUATE schema_version 1 작업이 아니다: " + job.stage());
        }
    }
}
