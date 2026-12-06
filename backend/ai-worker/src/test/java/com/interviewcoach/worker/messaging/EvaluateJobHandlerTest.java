package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.TranscriptSpan;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisJob;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisResult;
import com.networknt.schema.Schema;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.interviewcoach.worker.messaging.AnalysisMessagesTest.errors;
import static com.interviewcoach.worker.messaging.AnalysisMessagesTest.feedback;
import static com.interviewcoach.worker.messaging.AnalysisMessagesTest.job;
import static org.assertj.core.api.Assertions.assertThat;

/** 실패가 예외로 새지 않고, 모든 결과가 계약 스키마를 지키는지 본다. */
class EvaluateJobHandlerTest {

    private static final List<TranscriptSpan> SPANS = List.of(new TranscriptSpan(
        "00000000-0000-4000-8000-000000000001", 0, 4_000, "저는 일정 충돌을 직접 조율했습니다"));
    private static Schema result;

    @BeforeAll
    static void loadSchema() throws Exception {
        result = AnalysisMessagesTest.schema("analysis-result.schema.json");
    }

    private static AnalysisResult valid(AnalysisResult r) {
        assertThat(errors(result, r)).isEmpty();
        return r;
    }

    private static AnalysisJob withPayload(Map<String, Object> payload) {
        AnalysisJob j = job();
        return new AnalysisJob(j.schemaVersion(), j.eventId(), j.jobId(), j.roundId(), j.stage(),
            j.inputRevision(), j.attempt(), j.leaseToken(), payload);
    }

    @Test
    void succeedsWithQuestionFromPayload() {
        var seen = new String[1];
        var h = new EvaluateJobHandler(id -> Optional.of(SPANS), (q, s) -> {
            seen[0] = q;
            return feedback();
        });
        AnalysisResult r = valid(h.handle(job()));
        assertThat(r.status()).isEqualTo("SUCCEEDED");
        assertThat(seen[0]).isEqualTo("갈등을 해결한 경험");
    }

    @Test
    void missingQuestionIsNotRetriedAndSkipsLlm() {
        var calls = new AtomicInteger();
        var payload = new HashMap<>(job().payloadRef());
        payload.remove("question_text");
        var h = new EvaluateJobHandler(id -> Optional.of(SPANS), (q, s) -> {
            calls.incrementAndGet();
            return feedback();
        });
        AnalysisResult r = valid(h.handle(withPayload(payload)));
        assertThat(r.error().code()).isEqualTo(EvaluateJobHandler.INVALID_PAYLOAD);
        assertThat(r.error().retryable()).isFalse();
        assertThat(calls).hasValue(0);
    }

    @Test
    void unknownTranscriptIsNotRetried() {
        var h = new EvaluateJobHandler(id -> Optional.empty(), (q, s) -> feedback());
        AnalysisResult r = valid(h.handle(job()));
        assertThat(r.error().code()).isEqualTo(EvaluateJobHandler.TRANSCRIPT_NOT_FOUND);
        assertThat(r.error().retryable()).isFalse();
    }

    @Test
    void transcriptStoreDownIsRetried() {
        var h = new EvaluateJobHandler(id -> {
            throw new IllegalStateException("db down");
        }, (q, s) -> feedback());
        AnalysisResult r = valid(h.handle(job()));
        assertThat(r.error().code()).isEqualTo(EvaluateJobHandler.TRANSCRIPT_LOAD_FAILED);
        assertThat(r.error().retryable()).isTrue();
    }

    @Test
    void llmFailureIsRetriedAndEchoesLease() {
        var h = new EvaluateJobHandler(id -> Optional.of(SPANS), (q, s) -> {
            throw new RuntimeException("429");
        });
        AnalysisResult r = valid(h.handle(job()));
        assertThat(r.error().code()).isEqualTo(EvaluateJobHandler.LLM_CALL_FAILED);
        assertThat(r.error().retryable()).isTrue();
        assertThat(r.leaseToken()).isEqualTo(7);
        assertThat(r.inputRevision()).isEqualTo(2);
    }

    @Test
    void otherStageBecomesFailureInsteadOfException() {
        AnalysisJob j = job();
        var vision = new AnalysisJob(1, j.eventId(), j.jobId(), j.roundId(), "VISION_VERIFY",
            1, 1, 1, j.payloadRef());
        AnalysisResult r = new EvaluateJobHandler(id -> Optional.of(SPANS), (q, s) -> feedback()).handle(vision);
        assertThat(r.status()).isEqualTo("FAILED");
        assertThat(r.stage()).isEqualTo("VISION_VERIFY");
    }
}
