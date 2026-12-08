package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.TranscriptSpan;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisJob;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisResult;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** RabbitMQ·DB 없이 claim → 평가 → 결과의 attempt·lease 를 본다. 실제 왕복은 docs/research/pipe-01 E2E 기록. */
class EvaluateJobListenerTest {

    private static final List<TranscriptSpan> SPANS = List.of(new TranscriptSpan(
        "00000000-0000-4000-8000-000000000001", 0, 4_000, "저는 일정 충돌을 직접 조율했습니다"));

    /** JdbcTemplate 없이 claim·전사 조회만 흉내 낸다. */
    private static final class FakeStore extends AnalysisJobStore {
        Optional<Lease> lease = Optional.of(new Lease(1, 7L));
        Optional<List<TranscriptSpan>> spans = Optional.of(SPANS);
        final List<String> spanLookups = new ArrayList<>();

        FakeStore() {
            super(null, "test-worker");
        }

        @Override
        public Optional<Lease> claim(String jobId, String roundId, int inputRevision) {
            return lease;
        }

        @Override
        public Optional<List<TranscriptSpan>> finalSpans(String revisionId, String roundId) {
            spanLookups.add(revisionId + "@" + roundId);
            return spans;
        }
    }

    private static EvaluateJobListener listener(FakeStore store, AtomicInteger llmCalls) {
        return new EvaluateJobListener(store, (q, s) -> {
            llmCalls.incrementAndGet();
            return AnalysisMessagesTest.feedback();
        }, null, JsonMapper.builder().build());
    }

    @Test
    void resultCarriesLeaseFromDbNotFromMessage() {
        var store = new FakeStore();
        var calls = new AtomicInteger();
        AnalysisJob job = AnalysisMessagesTest.job();

        AnalysisResult r = listener(store, calls).process(job).orElseThrow();

        assertThat(r.status()).isEqualTo("SUCCEEDED");
        assertThat(r.attempt()).isEqualTo(1);
        assertThat(r.leaseToken()).isEqualTo(7L);
        assertThat(calls).hasValue(1);
        // 전사는 작업의 라운드로 한정해 읽는다
        assertThat(store.spanLookups).containsExactly(job.payloadRef().get("transcript_revision_id") + "@" + job.roundId());
    }

    @Test
    void jobAlreadyClaimedElsewhereProducesNoResultAndSkipsLlm() {
        var store = new FakeStore();
        store.lease = Optional.empty();
        var calls = new AtomicInteger();

        assertThat(listener(store, calls).process(AnalysisMessagesTest.job())).isEmpty();
        assertThat(calls).hasValue(0);
    }

    @Test
    void transcriptOfAnotherRoundIsNotFound() {
        var store = new FakeStore();
        store.spans = Optional.empty();
        var calls = new AtomicInteger();

        AnalysisResult r = listener(store, calls).process(AnalysisMessagesTest.job()).orElseThrow();

        assertThat(r.status()).isEqualTo("FAILED");
        assertThat(r.error().code()).isEqualTo(EvaluateJobHandler.TRANSCRIPT_NOT_FOUND);
        assertThat(r.leaseToken()).isEqualTo(7L);
        assertThat(calls).hasValue(0);
    }
}
