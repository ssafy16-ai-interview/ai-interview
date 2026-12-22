package com.interviewcoach.api.preparation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제 RabbitMQ 로 api 의 공고 분석 request-reply(direct reply-to)를 확인한다. ai-worker 자리는 같은 큐에서 답하는
 * 가짜 응답자가 맡는다. 일회용 RabbitMQ 를 띄우고 PREP_TEST_RABBITMQ_HOST 를 줄 때만 돈다(운영 브로커에 쓰지 않는다).
 */
@EnabledIfEnvironmentVariable(named = "PREP_TEST_RABBITMQ_HOST", matches = ".+")
class PostingAnalysisBrokerIntegrationTest {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static AnnotationConfigApplicationContext context;
    static volatile boolean answer = true;

    @BeforeAll
    static void start() {
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
            "preparation.analysis.enabled", "true", "preparation.analysis.reply-timeout-ms", "3000")));
        context.register(BrokerTestConfig.class, PostingAnalysisBroker.class);
        context.refresh();
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
    }

    @Test
    void sendsTheRequestAndReceivesTheReply() {
        answer = true;
        byte[] reply = context.getBean(PostingAnalysisGateway.class)
            .send(JSON.writeValueAsBytes(Map.of("role", "백엔드 개발자", "posting_text", "공고")));
        assertThat(reply).isNotNull();
        assertThat(JSON.readTree(reply).path("role").asString()).isEqualTo("백엔드 개발자");
    }

    @Test
    void returnsNullWhenNobodyAnswersInTime() {
        answer = false;
        long started = System.currentTimeMillis();
        byte[] reply = context.getBean(PostingAnalysisGateway.class).send(JSON.writeValueAsBytes(Map.of("role", "x")));
        assertThat(reply).isNull();
        assertThat(System.currentTimeMillis() - started).isBetween(2_500L, 10_000L);
        answer = true;
    }

    @EnableRabbit
    @Configuration(proxyBeanMethods = false)
    static class BrokerTestConfig {
        @Bean
        CachingConnectionFactory connectionFactory() {
            var factory = new CachingConnectionFactory(System.getenv("PREP_TEST_RABBITMQ_HOST"));
            factory.setUsername(System.getenv().getOrDefault("PREP_TEST_RABBITMQ_USER", "guest"));
            factory.setPassword(System.getenv().getOrDefault("PREP_TEST_RABBITMQ_PASSWORD", "guest"));
            return factory;
        }

        @Bean
        RabbitAdmin rabbitAdmin(CachingConnectionFactory connection) {
            return new RabbitAdmin(connection);
        }

        @Bean
        SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(CachingConnectionFactory connection) {
            var factory = new SimpleRabbitListenerContainerFactory();
            factory.setConnectionFactory(connection);
            return factory;
        }

        @Bean
        FakeWorker fakeWorker() {
            return new FakeWorker();
        }
    }

    static class FakeWorker {
        @RabbitListener(queues = PostingAnalysisBroker.QUEUE)
        public Message onMessage(Message request) {
            if (!answer) return null;
            var body = JSON.readTree(request.getBody());
            return MessageBuilder.withBody(JSON.writeValueAsBytes(Map.of("status", "OK",
                "role", body.path("role").asString()))).build();
        }
    }
}
