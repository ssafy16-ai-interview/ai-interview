package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Request;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import java.time.Clock;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * interview.preparation 큐의 공고 분석 요청에 답한다(RabbitMQ request-reply). 답은 요청의 reply-to 로 간다.
 * <p>
 * 어떤 실패도 재큐잉하지 않고 FAILED 로 답한다(같은 요청을 다시 받아 유료 호출을 반복하지 않게).
 * api 가 기다리는 기한 안에 끝낼 수 없는 요청은 모델을 부르지 않고 버린다(api 는 기한이 지나면 오류로 답한다).
 * 로그에는 공고·이력서 글을 남기지 않는다(NFR-09).
 */
public class PostingAnalysisListener {
    static final String QUEUE = "interview.preparation";
    /**
     * 공고 분석 모델 호출 제한({@link PreparationConfig#GENERATION_TIMEOUT}, 30초) + 이미지 자르기·응답 여유 1초.
     * 기한(api 대기 35초)까지 이만큼 남지 않았으면 시작하지 않는다. 그래서 큐에서 4초 넘게 기다린 요청은 버린다.
     */
    static final long REQUIRED_MS = PreparationConfig.GENERATION_TIMEOUT.toMillis() + 1_000;
    private static final Logger log = LoggerFactory.getLogger(PostingAnalysisListener.class);

    private final Function<Request, Result> analyzer;
    private final JsonMapper json;
    private final Clock clock;

    public PostingAnalysisListener(Function<Request, Result> analyzer, JsonMapper json, Clock clock) {
        this.analyzer = analyzer;
        this.json = json;
        this.clock = clock;
    }

    @RabbitListener(queues = QUEUE, ackMode = "AUTO", concurrency = "${worker.preparation.concurrency:3}")
    public Message onMessage(Message message) {
        Result result = handle(message.getBody());
        if (result == null) return null;
        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setDeliveryMode(org.springframework.amqp.core.MessageDeliveryMode.NON_PERSISTENT);
        return MessageBuilder.withBody(json.writeValueAsBytes(result)).andProperties(props).build();
    }

    /** null 이면 답하지 않는다(기한 안에 끝낼 수 없는 요청). 테스트에서 RabbitMQ 없이 부른다. */
    Result handle(byte[] body) {
        Request request;
        try {
            request = json.readValue(body, Request.class);
        } catch (RuntimeException e) {
            return Result.failed("INVALID_REQUEST");
        }
        if (request.deadline_epoch_ms() > 0 && clock.millis() + REQUIRED_MS > request.deadline_epoch_ms()) {
            log.info("공고 분석 요청을 api 기한 안에 끝낼 수 없어 버렸다");
            return null;
        }
        long started = clock.millis();
        try {
            Result result = analyzer.apply(request);
            log.info("공고 분석 끝 status={} images={} questions={} dropped={} ms={}", result.status(),
                request.images() == null ? 0 : request.images().size(), result.questions().size(),
                result.dropped_questions(), clock.millis() - started);
            return result;
        } catch (IllegalArgumentException e) {
            log.info("공고 분석 입력 거절: {}", e.getMessage());
            return Result.failed("INVALID_IMAGE");
        } catch (OutOfMemoryError e) {
            // 재전달되면 같은 메시지로 다시 죽으므로 실패로 답하고 끝낸다
            log.warn("공고 분석 메모리 부족 ms={}", clock.millis() - started);
            return Result.failed("INVALID_IMAGE");
        } catch (RuntimeException e) {
            Throwable cause = e;
            while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
            // 예외 메시지에는 모델 응답 일부가 들어갈 수 있어 클래스 이름만 남긴다
            log.warn("공고 분석 실패 cause={} ms={}", cause.getClass().getSimpleName(), clock.millis() - started);
            return Result.failed(timeout(cause) ? "TIMEOUT" : "LLM_FAILED");
        }
    }

    private static boolean timeout(Throwable cause) {
        String name = cause.getClass().getSimpleName().toLowerCase();
        return name.contains("timeout") || name.contains("interrupted");
    }
}
