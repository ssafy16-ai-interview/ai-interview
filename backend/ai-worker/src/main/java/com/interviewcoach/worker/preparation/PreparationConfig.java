package com.interviewcoach.worker.preparation;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicSetup;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import tools.jackson.databind.json.JsonMapper;

/**
 * 면접 사전정보 공고 분석. WORKER_PREPARATION_ENABLED 로 켠다(api 의 PREPARATION_ANALYSIS_ENABLED 와 같이).
 * <p>
 * 큐 선언은 api 의 PostingAnalysis 와 이름·속성이 같아야 한다(다르면 RabbitMQ 가 선언을 거절한다).
 * 요청은 기다리는 사람이 있는 동안만 의미가 있으므로 큐에 30초 넘게 머문 메시지는 버린다.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "worker.preparation.enabled", havingValue = "true")
class PreparationConfig {
    static final String JOBS_EXCHANGE = "interview.jobs";
    static final int QUEUE_TTL_MS = 30_000;
    /**
     * 공고 분석 모델 호출 제한. 큰 공고 캡처(1425x1888)는 옮겨 적기만으로 22초 안팎이 걸려 공용 제한(25초,
     * spring.ai.anthropic.timeout — 답변 평가·보고서 질문이 같이 씀)에 걸렸다. 공용 값은 그대로 두고 이 호출만 늘린다.
     * api 는 35초 기다리므로 30초 + 응답 여유 1초(PostingAnalysisListener.REQUIRED_MS)가 그 안에 든다.
     */
    static final Duration GENERATION_TIMEOUT = Duration.ofSeconds(30);

    @Bean
    Declarables preparationQueue() {
        var jobs = new DirectExchange(JOBS_EXCHANGE);
        var queue = QueueBuilder.nonDurable(PostingAnalysisListener.QUEUE).ttl(QUEUE_TTL_MS).build();
        return new Declarables(jobs, queue, BindingBuilder.bind(queue).to(jobs).with(PostingAnalysisListener.QUEUE));
    }

    @Bean
    PostingAnalysisService postingAnalysisService(ChatModel chatModel, Environment environment,
                                                  @Value("${worker.preparation.review-enabled:true}") boolean review) {
        String modelProperty = switch (environment.getRequiredProperty("spring.ai.model.chat")) {
            case "anthropic" -> "spring.ai.anthropic.chat.model";
            case "openai" -> "spring.ai.openai.chat.options.model";
            default -> throw new IllegalStateException("Unsupported provider for posting analysis");
        };
        // 검토 단계(면접 코치 역할 2차 호출)는 기본으로 켠다. 시간이 모자라거나 실패하면 코드 검사만 거친 결과를 낸다.
        // 생성·검토 모두 공고 분석 전용 모델(호출 제한 30초)을 쓴다. 검토 시간은 REVIEW_MAX_MS·기한으로 따로 줄인다.
        ChatModel model = generationModel(chatModel, environment);
        return new PostingAnalysisService(model, environment.getRequiredProperty(modelProperty),
            PostingAnalysisService.PROMPT_VERSION, review ? new QuestionReview(model) : null,
            PostingAnalysisService.REVIEW_MAX_MS, Clock.systemUTC());
    }

    /**
     * Anthropic 이면 같은 키·주소·모델 설정으로 호출 제한만 {@link #GENERATION_TIMEOUT} 인 모델을 따로 만든다.
     * 재시도는 하지 않는다(기다리는 사람이 있다). 다른 공급자는 받은 모델을 그대로 쓴다.
     */
    static ChatModel generationModel(ChatModel chatModel, Environment environment) {
        return generationModel(chatModel, environment, GENERATION_TIMEOUT);
    }

    static ChatModel generationModel(ChatModel chatModel, Environment environment, Duration timeout) {
        if (!(chatModel instanceof AnthropicChatModel anthropic)) return chatModel;
        String baseUrl = environment.getProperty("spring.ai.anthropic.base-url");
        String apiKey = environment.getProperty("spring.ai.anthropic.api-key");
        return AnthropicChatModel.builder()
            .anthropicClient(AnthropicSetup.setupSyncClient(blankToNull(baseUrl), blankToNull(apiKey), timeout, 0, null, Map.of()))
            .options(anthropic.getOptions())
            .build();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    @Bean
    PostingAnalysisListener postingAnalysisListener(PostingAnalysisService service) {
        return new PostingAnalysisListener(service::analyze, JsonMapper.builder().build(), Clock.systemUTC());
    }
}
