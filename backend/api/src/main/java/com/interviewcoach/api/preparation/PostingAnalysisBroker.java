package com.interviewcoach.api.preparation;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 공고 분석 요청을 ai-worker 에 보내고 답을 기다린다(RabbitMQ request-reply, direct reply-to).
 * <p>
 * 큐 선언은 ai-worker 의 PreparationConfig 와 이름·속성이 같아야 한다. 요청은 디스크에 쓰지 않고(비영속)
 * 30초가 지나면 큐에서 사라진다. 공고 이미지·글을 DB 나 파일에 남기지 않기 위해 비동기 작업 테이블 대신 이 방식을 쓴다.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "preparation.analysis.enabled", havingValue = "true")
class PostingAnalysisBroker {
    static final String JOBS = "interview.jobs";
    static final String QUEUE = "interview.preparation";
    static final int QUEUE_TTL_MS = 30_000;

    @Bean
    Declarables preparationQueue() {
        var jobs = new DirectExchange(JOBS);
        var queue = QueueBuilder.nonDurable(QUEUE).ttl(QUEUE_TTL_MS).build();
        return new Declarables(jobs, queue, BindingBuilder.bind(queue).to(jobs).with(QUEUE));
    }

    @Bean
    PostingAnalysisGateway postingAnalysisGateway(ConnectionFactory connections,
            @Value("${preparation.analysis.reply-timeout-ms:35000}") long timeoutMs) {
        // 평가 작업용 RabbitTemplate(mandatory·확인 콜백)과 섞지 않도록 답 기다리기 전용 템플릿을 따로 둔다
        var rabbit = new RabbitTemplate(connections);
        rabbit.setReplyTimeout(timeoutMs);
        return body -> {
            MessageProperties props = new MessageProperties();
            props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            props.setDeliveryMode(MessageDeliveryMode.NON_PERSISTENT);
            props.setExpiration(Long.toString(timeoutMs));
            Message reply = rabbit.sendAndReceive(JOBS, QUEUE, MessageBuilder.withBody(body).andProperties(props).build());
            return reply == null ? null : reply.getBody();
        };
    }
}
