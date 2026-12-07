package com.interviewcoach.api.analysis;

import com.interviewcoach.api.analysis.AnalysisResultHandler.EvaluationResult;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Failure;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Outcome;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Success;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@ConditionalOnProperty(name = "analysis.rabbit.results-listener-enabled", havingValue = "true")
class AnalysisResultListener {
    private final JsonMapper json;
    private final AnalysisResultHandler handler;

    AnalysisResultListener(JsonMapper json, AnalysisResultHandler handler) {
        this.json = json;
        this.handler = handler;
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
        try {
            handler.handle(result, payloadHash(message.getBody()));
        } catch (RuntimeException e) {
            throw new AmqpRejectAndDontRequeueException("LLM evaluation result handler failed");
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
