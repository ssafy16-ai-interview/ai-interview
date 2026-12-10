package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.LanguageFeedbackService;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * 실제 평가 worker. {@code worker.evaluate.enabled=true} 일 때만 켠다(기본은 꺼져 있어 DB·LLM 없이도 기동된다).
 * <p>
 * 큐·교환기 선언은 api 의 AnalysisBroker 와 이름·속성이 같아야 한다(다르면 RabbitMQ 가 선언을 거절한다).
 * 어느 쪽이 먼저 떠도 되도록 양쪽이 같은 선언을 한다.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "worker.evaluate.enabled", havingValue = "true")
public class WorkerMessagingConfig {

    static final String JOBS_EXCHANGE = "interview.jobs";
    static final String RESULTS_EXCHANGE = "interview.results";
    static final String RESULTS_ROUTING_KEY = "analysis.results";

    @Bean
    Declarables analysisQueues() {
        var jobs = new DirectExchange(JOBS_EXCHANGE);
        var results = new DirectExchange(RESULTS_EXCHANGE);
        var evaluate = QueueBuilder.durable(EvaluateJobListener.EVALUATE_QUEUE)
            .deadLetterExchange(JOBS_EXCHANGE).deadLetterRoutingKey(EvaluateJobListener.EVALUATE_QUEUE + ".dlq").build();
        var evaluateDlq = QueueBuilder.durable(EvaluateJobListener.EVALUATE_QUEUE + ".dlq").build();
        var analysisResults = QueueBuilder.durable(RESULTS_ROUTING_KEY)
            .deadLetterExchange(RESULTS_EXCHANGE).deadLetterRoutingKey(RESULTS_ROUTING_KEY + ".dlq").build();
        var resultsDlq = QueueBuilder.durable(RESULTS_ROUTING_KEY + ".dlq").build();
        return new Declarables(jobs, results, evaluate, evaluateDlq, analysisResults, resultsDlq,
            BindingBuilder.bind(evaluate).to(jobs).with(EvaluateJobListener.EVALUATE_QUEUE),
            BindingBuilder.bind(evaluateDlq).to(jobs).with(EvaluateJobListener.EVALUATE_QUEUE + ".dlq"),
            BindingBuilder.bind(analysisResults).to(results).with(RESULTS_ROUTING_KEY),
            BindingBuilder.bind(resultsDlq).to(results).with(RESULTS_ROUTING_KEY + ".dlq"));
    }

    @Bean
    AnalysisJobStore analysisJobStore(JdbcTemplate jdbc) {
        return new AnalysisJobStore(jdbc, "ai-worker@" + hostName());
    }

    @Bean
    LanguageFeedbackService languageFeedbackService(ChatModel chatModel, Environment environment) {
        String modelProperty = switch (environment.getRequiredProperty("spring.ai.model.chat")) {
            case "anthropic" -> "spring.ai.anthropic.chat.model";
            case "openai" -> "spring.ai.openai.chat.options.model";
            default -> throw new IllegalStateException("Unsupported provider for language evaluation");
        };
        return new LanguageFeedbackService(chatModel, environment.getRequiredProperty(modelProperty));
    }

    @Bean
    EvaluateJobListener evaluateJobListener(AnalysisJobStore store, LanguageFeedbackService feedback,
                                            RabbitTemplate rabbit) {
        return new EvaluateJobListener(store, feedback::evaluate, rabbit, JsonMapper.builder().build());
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown";
        }
    }
}
