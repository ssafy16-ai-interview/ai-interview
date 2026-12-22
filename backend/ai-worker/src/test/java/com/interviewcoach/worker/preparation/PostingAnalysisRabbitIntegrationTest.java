package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Request;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 RabbitMQ 로 worker 의 공고 분석 리스너가 reply-to 로 답하는지 본다(모델은 가짜).
 * 큐 선언은 PreparationConfig 그대로 쓴다. 같은 브로커에서 api 의 PostingAnalysisBrokerIntegrationTest 와 함께 돌리면
 * 양쪽 선언이 다를 때 RabbitMQ 가 거절하므로 선언이 같은지도 확인된다.
 * 일회용 RabbitMQ 를 띄우고 PREP_TEST_RABBITMQ_HOST 를 줄 때만 돈다.
 */
@EnabledIfEnvironmentVariable(named = "PREP_TEST_RABBITMQ_HOST", matches = ".+")
class PostingAnalysisRabbitIntegrationTest {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static AnnotationConfigApplicationContext context;

    @BeforeAll
    static void start() {
        context = new AnnotationConfigApplicationContext(TestConfig.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) context.close();
    }

    @Test
    void answersOnTheReplyQueue() {
        var rabbit = new RabbitTemplate(context.getBean(CachingConnectionFactory.class));
        rabbit.setReplyTimeout(10_000);
        Message reply = rabbit.sendAndReceive("interview.jobs", PostingAnalysisListener.QUEUE,
            MessageBuilder.withBody(JSON.writeValueAsBytes(new Request("백엔드 개발자", "공고", "", List.of(),
                System.currentTimeMillis() + 35_000))).setDeliveryMode(MessageDeliveryMode.NON_PERSISTENT).build());
        assertThat(reply).isNotNull();
        Result result = JSON.readValue(reply.getBody(), Result.class);
        assertThat(result.status()).isEqualTo("OK");
        assertThat(result.role()).isEqualTo("백엔드 개발자");
    }

    @EnableRabbit
    @Configuration(proxyBeanMethods = false)
    static class TestConfig {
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
        Declarables preparationQueue() {
            return new PreparationConfig().preparationQueue();
        }

        @Bean
        PostingAnalysisListener postingAnalysisListener() {
            return new PostingAnalysisListener(request -> new Result("OK", null, "", List.of(), request.role(),
                List.of(), List.of(), 0, 0, "fake", PostingAnalysisService.PROMPT_VERSION), JSON, Clock.systemUTC());
        }
    }
}
