package com.interviewcoach.api.analysis;

import com.interviewcoach.api.analysis.AnalysisResultHandler.EvaluationResult;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Failure;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Outcome;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Success;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "analysis.rabbit.results-listener-enabled", havingValue = "true")
class AnalysisResultListener {
    private static final Logger log = LoggerFactory.getLogger(AnalysisResultListener.class);
    // DB 잠금 충돌·연결 끊김처럼 다시 하면 풀릴 수 있는 실패만 이 간격으로 다시 처리한다(총 3회).
    private static final List<Duration> TRANSIENT_BACKOFF = List.of(Duration.ofSeconds(1), Duration.ofSeconds(3));

    private final JsonMapper json;
    private final AnalysisResultHandler handler;
    private final List<Duration> transientBackoff;

    @Autowired
    AnalysisResultListener(JsonMapper json, AnalysisResultHandler handler) {
        this(json, handler, TRANSIENT_BACKOFF);
    }

    AnalysisResultListener(JsonMapper json, AnalysisResultHandler handler, List<Duration> transientBackoff) {
        this.json = json;
        this.handler = handler;
        this.transientBackoff = List.copyOf(transientBackoff);
    }

    @RabbitListener(queues = AnalysisBroker.ANALYSIS_RESULTS, ackMode = "AUTO")
    public void receive(Message message) {
        EvaluationResult result;
        try {
            result = decode(json.readTree(message.getBody()));
        } catch (JacksonException | IllegalArgumentException e) {
            // Jackson errors can include input excerpts. Do not propagate the payload to broker logs.
            throw new AmqpRejectAndDontRequeueException("Invalid LLM evaluation result");
        }
        String hash = payloadHash(message.getBody());
        for (int attempt = 0; ; attempt++) {
            try {
                handler.handle(result, hash);
                return;
            } catch (RuntimeException e) {
                if (!isTransient(e)) {
                    // 내용이 틀린 결과(검증 실패·같은 event_id 다른 본문 등)는 다시 해도 같다. 바로 실패 큐로 보낸다.
                    throw new AmqpRejectAndDontRequeueException("LLM evaluation result handler failed");
                }
                if (attempt >= transientBackoff.size()) {
                    // 핸들러 트랜잭션은 롤백됐으므로 작업은 RUNNING 그대로다. 기한(EvaluationQueue.expire)이 라운드를 닫는다.
                    log.warn("LLM evaluation result for job {} dead-lettered after {} transient failures ({})",
                        result.jobId(), attempt + 1, e.getClass().getSimpleName());
                    throw new AmqpRejectAndDontRequeueException("LLM evaluation result handler kept failing");
                }
                pause(transientBackoff.get(attempt));
            }
        }
    }

    /** 다시 처리하면 성공할 수 있는 실패. 핸들러는 한 트랜잭션이고 event_id 로 중복을 걸러 재처리해도 안전하다. */
    static boolean isTransient(RuntimeException e) {
        return e instanceof TransientDataAccessException || e instanceof RecoverableDataAccessException
            || e instanceof DataAccessResourceFailureException || e instanceof CannotCreateTransactionException;
    }

    private static void pause(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            // 종료 중이면 결과를 버리지 않고 큐에 되돌린다.
            throw new ImmediateRequeueAmqpException("Interrupted before retrying LLM evaluation result");
        }
    }

    private static String payloadHash(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static EvaluationResult decode(JsonNode root) {
        require(root != null && root.isObject() && intField(root, "schema_version", 1) == 1
            && AnalysisJobPublisher.LLM_EVALUATE.equals(textField(root, "stage")));
        Outcome outcome = switch (textField(root, "status")) {
            case "SUCCEEDED" -> success(root);
            case "FAILED" -> failure(root.path("error"));
            default -> throw new IllegalArgumentException("Unexpected result status");
        };
        JsonNode lease = root.path("lease_token");
        require(lease.isIntegralNumber() && lease.canConvertToLong() && lease.asLong() >= 0);
        return new EvaluationResult(uuidField(root, "event_id"), uuidField(root, "job_id"),
            uuidField(root, "round_id"), intField(root, "input_revision", 1),
            intField(root, "attempt", 0), lease.asLong(), outcome);
    }

    private static Success success(JsonNode root) {
        JsonNode feedback = root.path("result");
        require(feedback.isObject() && feedback.path("summary").isString()
            && feedback.path("strengths").isArray() && feedback.path("items").isArray()
            && feedback.path("followup_candidates").isArray());
        return new Success(textField(root, "model"), textField(root, "prompt_version"),
            textField(root, "rubric_version"), feedback);
    }

    private static Failure failure(JsonNode error) {
        String code = textField(error, "code");
        JsonNode retryable = error.path("retryable");
        require(code.codePointCount(0, code.length()) <= 60 && retryable.isBoolean());
        return new Failure(code, retryable.asBoolean());
    }

    private static UUID uuidField(JsonNode object, String key) {
        String raw = textField(object, key);
        UUID value = UUID.fromString(raw);
        require(value.toString().equalsIgnoreCase(raw));
        return value;
    }

    private static int intField(JsonNode object, String key, int minimum) {
        JsonNode field = object.path(key);
        require(field.isIntegralNumber() && field.canConvertToInt() && field.asInt() >= minimum);
        return field.asInt();
    }

    private static String textField(JsonNode object, String key) {
        JsonNode field = object.path(key);
        require(field.isString());
        return field.asString();
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException("Unexpected evaluation result field");
        }
    }
}
