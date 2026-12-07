package com.interviewcoach.api.analysis;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public class AnalysisJobPublisher {
    static final String LLM_EVALUATE = "LLM_EVALUATE";
    private static final Duration CONFIRM_TIMEOUT = Duration.ofSeconds(5);
    private final RabbitTemplate rabbit;
    private final JsonMapper json;

    public AnalysisJobPublisher(RabbitTemplate rabbit, JsonMapper json) {
        this.rabbit = rabbit;
        this.json = json;
    }

    public void publish(EvaluationJob job) {
        send(AnalysisBroker.JOBS, AnalysisBroker.EVALUATE, wireJob(job));
    }

    ObjectNode wireJob(EvaluationJob job) {
        var body = json.createObjectNode()
            .put("schema_version", 1)
            .put("event_id", job.eventId().toString())
            .put("job_id", job.jobId().toString())
            .put("round_id", job.roundId().toString())
            .put("stage", LLM_EVALUATE)
            .put("input_revision", job.inputRevision())
            .put("attempt", job.attempt())
            .put("lease_token", job.leaseToken());
        body.putObject("payload_ref")
            .put("transcript_revision_id", job.transcriptRevisionId().toString())
            .put("question_text", job.questionText())
            .put("question_category", job.questionCategory().name())
            .put("rubric_version", job.rubricVersion());
        return body;
    }

    void send(String exchange, String routingKey, JsonNode body) {
        var message = MessageBuilder.withBody(json.writeValueAsBytes(body))
            .setContentType(MessageProperties.CONTENT_TYPE_JSON)
            .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
            .setMessageId(body.path("event_id").asString()).build();
        // Correlation ID identifies this send. The message event ID stays stable across retries.
        var correlation = new CorrelationData();
        rabbit.send(exchange, routingKey, message, correlation);
        try {
            var confirm = correlation.getFuture().get(CONFIRM_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (!confirm.ack() || correlation.getReturned() != null) {
                throw new IllegalStateException("RabbitMQ did not accept the evaluation job for routing");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for evaluation job confirmation", e);
        } catch (TimeoutException | ExecutionException e) {
            throw new IllegalStateException("Evaluation job confirmation unavailable", e);
        }
    }

    public record EvaluationJob(UUID eventId, UUID jobId, UUID roundId, int inputRevision, int attempt,
                                long leaseToken, UUID transcriptRevisionId, String questionText,
                                QuestionCategory questionCategory, String rubricVersion) {
        public EvaluationJob {
            Objects.requireNonNull(eventId);
            Objects.requireNonNull(jobId);
            Objects.requireNonNull(roundId);
            Objects.requireNonNull(transcriptRevisionId);
            Objects.requireNonNull(questionCategory);
            if (inputRevision < 1 || attempt < 0 || leaseToken < 0 || rubricVersion == null
                || rubricVersion.isBlank() || questionText == null || questionText.isBlank()
                || questionText.codePointCount(0, questionText.length()) > 2000) {
                throw new IllegalArgumentException("Invalid evaluation job");
            }
        }
    }

    public enum QuestionCategory { GENERAL, EXPERIENCE, MOTIVATION, TECHNICAL }
}
