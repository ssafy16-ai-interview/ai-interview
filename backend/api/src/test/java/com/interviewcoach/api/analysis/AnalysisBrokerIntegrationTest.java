package com.interviewcoach.api.analysis;

import com.interviewcoach.api.analysis.AnalysisJobPublisher.EvaluationJob;
import com.interviewcoach.api.analysis.AnalysisJobPublisher.QuestionCategory;
import com.interviewcoach.api.analysis.AnalysisResultHandler.EvaluationResult;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Failure;
import com.interviewcoach.api.analysis.AnalysisResultHandler.Success;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "PIPE_TEST_RABBITMQ_VHOST", matches = "pipe01-test-.+")
class AnalysisBrokerIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BlockingQueue<EvaluationResult> HANDLED = new LinkedBlockingQueue<>();
    private static AnnotationConfigApplicationContext context;
    private static RabbitTemplate rabbit;
    private static AnalysisJobPublisher publisher;

    @BeforeAll
    static void start() {
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
            Map.of("analysis.rabbit.results-listener-enabled", "true")));
        context.register(BrokerTestConfig.class, AnalysisBroker.class,
            AnalysisJobPublisher.class, AnalysisResultListener.class);
        context.refresh();
        rabbit = context.getBean(RabbitTemplate.class);
        publisher = context.getBean(AnalysisJobPublisher.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void roundTripsSyntheticFeedback() throws Exception {
        EvaluationJob job = newJob();
        publisher.publish(job);

        ObjectNode incoming = receiveJob(job);
        Map<String, String> syntheticTranscripts = Map.of(job.transcriptRevisionId().toString(),
            "테스트를 추가해 오류를 재현한 뒤 수정했습니다.");
        String transcript = syntheticTranscripts.get(incoming.path("payload_ref")
            .path("transcript_revision_id").asString());
        assertThat(transcript).isNotBlank();
        ObjectNode result = resultFor(incoming).put("status", "SUCCEEDED")
            .put("model", "synthetic").put("prompt_version", "test-v1").put("rubric_version", "experience-v1");
        var feedback = result.putObject("result").put("summary", "문제 해결 과정을 설명했어요.");
        feedback.putArray("strengths").add("직접 한 행동을 말했어요.");
        feedback.putArray("items");
        feedback.putArray("followup_candidates").addObject()
            .put("text", "어떤 테스트를 추가했나요?").put("rationale", "재현 과정을 구체화합니다.")
            .putArray("source_span_ids");
        sendResult(result);

        EvaluationResult received = HANDLED.poll(10, TimeUnit.SECONDS);
        assertCorrelation(received, job, result);
        assertThat(received.outcome()).isInstanceOfSatisfying(Success.class, success -> {
            assertThat(success.model()).isEqualTo("synthetic");
            assertThat(success.feedback().path("followup_candidates").get(0).path("text").asString())
                .isEqualTo("어떤 테스트를 추가했나요?");
        });
    }

    @Test
    void deliversRetryableModelTimeoutAsFailure() throws Exception {
        EvaluationJob job = newJob();
        publisher.publish(job);
        ObjectNode result = resultFor(receiveJob(job)).put("status", "FAILED");
        result.putObject("error").put("code", "LLM_TIMEOUT").put("retryable", true);
        sendResult(result);

        EvaluationResult received = HANDLED.poll(10, TimeUnit.SECONDS);
        assertCorrelation(received, job, result);
        assertThat(received.outcome()).isEqualTo(new Failure("LLM_TIMEOUT", true));
    }

    @Test
    void deadLettersMalformedResultWithoutDispatch() {
        ObjectNode result = JSON.createObjectNode().put("schema_version", 1).put("status", "FAILED");
        sendResult(result);

        Message rejected = rabbit.receive(AnalysisBroker.RESULTS_DLQ, 10_000);
        assertThat(rejected).isNotNull();
        assertThat(JSON.readTree(rejected.getBody())).isEqualTo(result);
        assertThat(HANDLED).isEmpty();
    }

    @Test
    void publisherReportsUnroutableMessageEvenWhenExchangeConfirms() {
        var binding = BindingBuilder.bind(new Queue(AnalysisBroker.EVALUATE))
            .to(new DirectExchange(AnalysisBroker.JOBS)).with(AnalysisBroker.EVALUATE);
        var admin = context.getBean(RabbitAdmin.class);
        admin.removeBinding(binding);
        try {
            assertThatThrownBy(() -> publisher.publish(newJob()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("routing");
        } finally {
            admin.declareBinding(binding);
        }
    }

    private static EvaluationJob newJob() {
        return new EvaluationJob(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 2, 1,
            3_000_000_000L, UUID.randomUUID(), "문제를 해결한 경험을 말해 주세요.",
            QuestionCategory.EXPERIENCE, "experience-v1");
    }

    private static ObjectNode receiveJob(EvaluationJob job) {
        Message message = rabbit.receive(AnalysisBroker.EVALUATE, 10_000);
        assertThat(message).isNotNull();
        assertThat(message.getMessageProperties().getContentType()).isEqualTo("application/json");
        assertThat(message.getMessageProperties().getMessageId()).isEqualTo(job.eventId().toString());
        var body = (ObjectNode) JSON.readTree(message.getBody());
        assertThat(body.path("schema_version").asInt()).isEqualTo(1);
        assertThat(body.path("stage").asString()).isEqualTo("LLM_EVALUATE");
        assertThat(body.path("payload_ref").path("question_text").asString()).isEqualTo(job.questionText());
        return body;
    }

    private static ObjectNode resultFor(ObjectNode job) {
        ObjectNode result = job.deepCopy();
        result.remove("payload_ref");
        return result.put("event_id", UUID.randomUUID().toString());
    }

    private static void sendResult(ObjectNode result) {
        rabbit.send(AnalysisBroker.RESULTS, AnalysisBroker.ANALYSIS_RESULTS,
            MessageBuilder.withBody(JSON.writeValueAsBytes(result))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON).build());
    }

    private static void assertCorrelation(EvaluationResult received, EvaluationJob job, ObjectNode wireResult) {
        assertThat(received).isNotNull();
        assertThat(received.eventId().toString()).isEqualTo(wireResult.path("event_id").asString());
        assertThat(received.jobId()).isEqualTo(job.jobId());
        assertThat(received.roundId()).isEqualTo(job.roundId());
        assertThat(received.inputRevision()).isEqualTo(job.inputRevision());
        assertThat(received.attempt()).isEqualTo(job.attempt());
        assertThat(received.leaseToken()).isEqualTo(job.leaseToken());
    }

    @EnableRabbit
    @Configuration(proxyBeanMethods = false)
    static class BrokerTestConfig {
        @Bean
        JsonMapper jsonMapper() {
            return JSON;
        }

        @Bean
        AnalysisResultHandler analysisResultHandler() {
            return (result, payloadHash) -> HANDLED.add(result);
        }

        @Bean
        CachingConnectionFactory connectionFactory() {
            var factory = new CachingConnectionFactory(System.getenv("RABBITMQ_HOST"));
            factory.setUsername(System.getenv("RABBITMQ_USER"));
            factory.setPassword(System.getenv("RABBITMQ_PASSWORD"));
            factory.setVirtualHost(System.getenv("PIPE_TEST_RABBITMQ_VHOST"));
            factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
            factory.setPublisherReturns(true);
            return factory;
        }

        @Bean
        RabbitAdmin rabbitAdmin(CachingConnectionFactory connection) {
            return new RabbitAdmin(connection);
        }

        @Bean
        RabbitTemplate rabbitTemplate(CachingConnectionFactory connection) {
            var template = new RabbitTemplate(connection);
            template.setMandatory(true);
            return template;
        }

        @Bean
        SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(CachingConnectionFactory connection) {
            var factory = new SimpleRabbitListenerContainerFactory();
            factory.setConnectionFactory(connection);
            return factory;
        }
    }
}
