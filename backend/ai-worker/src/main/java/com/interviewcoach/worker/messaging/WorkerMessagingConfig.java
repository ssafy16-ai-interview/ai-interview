package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.LanguageFeedbackService;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.AnthropicSetup;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Map;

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
        String evaluateModel = environment.getProperty("worker.evaluate.model", "").trim();
        if (!evaluateModel.isEmpty() && chatModel instanceof AnthropicChatModel) {
            return new LanguageFeedbackService(evaluationModel(environment, evaluateModel), evaluateModel);
        }
        return new LanguageFeedbackService(chatModel, environment.getRequiredProperty(modelProperty));
    }

    /** Claude 5 세대는 생각이 항상 켜져 생각 토큰도 max_tokens 를 쓴다. 비교 실측(ai-03-feedback.md 6차)과 같은 값이다. */
    static final int THINKING_MAX_TOKENS = 16_000;
    static final int MAX_TOKENS = 4_096;

    /**
     * 답변 채점만 다른 Claude 모델(EVALUATE_MODEL)로 부른다. 공고 분석·코치는 ANTHROPIC_CHAT_MODEL 그대로다.
     * 키·주소·호출 제한은 공용 anthropic 설정을 따르고 재시도는 하지 않는다.
     */
    static ChatModel evaluationModel(Environment environment, String model) {
        String baseUrl = environment.getProperty("spring.ai.anthropic.base-url");
        String apiKey = environment.getProperty("spring.ai.anthropic.api-key");
        Duration timeout = environment.getProperty("spring.ai.anthropic.timeout", Duration.class, Duration.ofSeconds(25));
        int maxTokens = LanguageFeedbackService.sendsTemperature(model) ? MAX_TOKENS : THINKING_MAX_TOKENS;
        return AnthropicChatModel.builder()
            .anthropicClient(AnthropicSetup.setupSyncClient(blankToNull(baseUrl), blankToNull(apiKey), timeout, 0, null, Map.of()))
            .options(AnthropicChatOptions.builder().model(model).maxTokens(maxTokens).build())
            .build();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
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
