package com.interviewcoach.worker.preparation;

import java.time.Clock;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.QueueBuilder;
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
        return new PostingAnalysisService(chatModel, environment.getRequiredProperty(modelProperty),
            PostingAnalysisService.PROMPT_VERSION, review ? new QuestionReview(chatModel) : null,
            PostingAnalysisService.REVIEW_MAX_MS, Clock.systemUTC());
    }

    @Bean
    PostingAnalysisListener postingAnalysisListener(PostingAnalysisService service) {
        return new PostingAnalysisListener(service::analyze, JsonMapper.builder().build(), Clock.systemUTC());
    }
}
