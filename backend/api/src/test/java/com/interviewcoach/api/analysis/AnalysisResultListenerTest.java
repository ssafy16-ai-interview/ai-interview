package com.interviewcoach.api.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** DB 없이 결과 리스너의 실패 분류만 본다. 실제 저장·DLQ 왕복은 StoredAnalysisResultTest·AnalysisBrokerIntegrationTest. */
class AnalysisResultListenerTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void retriesTransientDatabaseFailuresAndAcksOnceStored() {
        var listener = listener((result, hash) -> {
            if (calls.incrementAndGet() < 3) throw new CannotAcquireLockException("deadlock");
        });

        assertThatNoException().isThrownBy(() -> listener.receive(failureResult()));
        assertThat(calls).hasValue(3);
    }

    @Test
    void deadLettersAfterBoundedTransientRetries() {
        var listener = listener((result, hash) -> {
            calls.incrementAndGet();
            throw new CannotCreateTransactionException("database unavailable");
        });

        assertThatThrownBy(() -> listener.receive(failureResult()))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(calls).hasValue(3);
    }

    @Test
    void deadLettersPermanentFailuresWithoutRetry() {
        var invalid = listener((result, hash) -> {
            calls.incrementAndGet();
            throw new IllegalArgumentException("Evidence does not belong to the analyzed transcript");
        });
        assertThatThrownBy(() -> invalid.receive(failureResult()))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(calls).hasValue(1);

        var constraint = listener((result, hash) -> {
            calls.incrementAndGet();
            throw new DataIntegrityViolationException("check constraint");
        });
        assertThatThrownBy(() -> constraint.receive(failureResult()))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(calls).hasValue(2);
    }

    @Test
    void deadLettersUnreadablePayloadWithoutCallingTheHandler() {
        var listener = listener((result, hash) -> calls.incrementAndGet());

        assertThatThrownBy(() -> listener.receive(new Message("{\"schema_version\":1".getBytes(StandardCharsets.UTF_8))))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> listener.receive(message(failurePayload().put("status", "DONE"))))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(calls).hasValue(0);
    }

    @Test
    void classifiesConnectionLossAsTransient() {
        assertThat(AnalysisResultListener.isTransient(new CannotGetJdbcConnectionException("pool"))).isTrue();
        assertThat(AnalysisResultListener.isTransient(new IllegalStateException("bug"))).isFalse();
    }

    private AnalysisResultListener listener(AnalysisResultHandler handler) {
        return new AnalysisResultListener(json, handler, List.of(Duration.ZERO, Duration.ZERO));
    }

    private Message failureResult() {
        return message(failurePayload());
    }

    private Message message(ObjectNode payload) {
        return new Message(json.writeValueAsBytes(payload));
    }

    private ObjectNode failurePayload() {
        var root = json.createObjectNode().put("schema_version", 1).put("event_id", UUID.randomUUID().toString())
            .put("job_id", UUID.randomUUID().toString()).put("round_id", UUID.randomUUID().toString())
            .put("stage", "LLM_EVALUATE").put("input_revision", 1).put("attempt", 1).put("lease_token", 1)
            .put("status", "FAILED");
        root.putObject("error").put("code", "LLM_TIMEOUT").put("retryable", true);
        return root;
    }
}
