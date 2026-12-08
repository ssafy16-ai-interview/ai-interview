package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.LanguageFeedback;
import com.interviewcoach.worker.feedback.TranscriptSpan;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisJob;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * interview.evaluate 큐 → claim → 평가 → interview.results 발행.
 * <p>
 * 이미 다른 worker 가 가져갔거나 기한이 지난 작업은 결과 없이 ACK 한다(api 의 만료 처리가 정리한다).
 * 결과를 못 보내면 재큐잉하지 않고 실패 큐로 보낸다. claim 이 끝난 작업이라 다시 받아도 실행할 수 없기 때문이다.
 */
public class EvaluateJobListener {

    static final String EVALUATE_QUEUE = "interview.evaluate";

    private static final Logger log = LoggerFactory.getLogger(EvaluateJobListener.class);

    private final AnalysisJobStore store;
    private final BiFunction<String, List<TranscriptSpan>, LanguageFeedback> evaluator;
    private final RabbitTemplate rabbit;
    private final JsonMapper json;

    public EvaluateJobListener(AnalysisJobStore store,
                               BiFunction<String, List<TranscriptSpan>, LanguageFeedback> evaluator,
                               RabbitTemplate rabbit, JsonMapper json) {
        this.store = store;
        this.evaluator = evaluator;
        this.rabbit = rabbit;
        this.json = json;
    }

    @RabbitListener(queues = EVALUATE_QUEUE, ackMode = "AUTO")
    public void onMessage(Message message) {
        AnalysisJob received;
        try {
            received = json.readValue(message.getBody(), AnalysisJob.class);
        } catch (RuntimeException e) {
            throw new AmqpRejectAndDontRequeueException("작업 메시지를 읽을 수 없다", e);
        }
        Optional<AnalysisResult> result = process(received);
        result.ifPresent(this::publish);
    }

    /** 실행권을 얻었으면 결과, 못 얻었으면 empty. 테스트에서 RabbitMQ 없이 부른다. */
    Optional<AnalysisResult> process(AnalysisJob received) {
        if (received.jobId() == null || received.roundId() == null) {
            throw new AmqpRejectAndDontRequeueException("job_id·round_id 가 없는 작업");
        }
        Optional<AnalysisJobStore.Lease> lease = store.claim(received.jobId(), received.roundId(),
            received.inputRevision());
        if (lease.isEmpty()) {
            log.info("실행권 없음(이미 처리 중이거나 기한 지남) job={}", received.jobId());
            return Optional.empty();
        }
        AnalysisJob job = new AnalysisJob(received.schemaVersion(), received.eventId(), received.jobId(),
            received.roundId(), received.stage(), received.inputRevision(), lease.get().attempt(),
            lease.get().leaseToken(), received.payloadRef());
        EvaluateJobHandler handler = new EvaluateJobHandler(
            revision -> store.finalSpans(revision, job.roundId()), evaluator);
        AnalysisResult result = handler.handle(job);
        log.info("평가 끝 job={} attempt={} status={}", job.jobId(), job.attempt(), result.status());
        return Optional.of(result);
    }

    private void publish(AnalysisResult result) {
        MessageProperties props = new MessageProperties();
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setMessageId(result.eventId());
        try {
            rabbit.send(WorkerMessagingConfig.RESULTS_EXCHANGE, WorkerMessagingConfig.RESULTS_ROUTING_KEY,
                MessageBuilder.withBody(json.writeValueAsBytes(result)).andProperties(props).build());
        } catch (RuntimeException e) {
            throw new AmqpRejectAndDontRequeueException("결과를 보내지 못했다 job=" + result.jobId(), e);
        }
    }
}
