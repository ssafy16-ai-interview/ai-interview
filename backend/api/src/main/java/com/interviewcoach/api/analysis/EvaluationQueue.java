package com.interviewcoach.api.analysis;

import com.interviewcoach.api.media.OriginalVideoStored;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * 조각 STT 전사(vision → /internal/.../transcripts)와 원본 영상이 모두 준비되면 LLM_EVALUATE 작업을
 * outbox 에 넣고, 0.5초마다 RabbitMQ 로 보낸다. 둘 중 늦게 끝난 쪽이 {@link #enqueueIfReady} 를 부른다.
 * Mock 프로필의 합성 전사 흐름(MockInterviewAnalysis)은 STT 전사가 있으면 물러난다.
 */
@Component
@EnableScheduling
public class EvaluationQueue {
    static final String RUBRIC_VERSION = "v1";

    private final EvaluationQueueMapper store;
    private final AnalysisJobPublisher bus;
    private final JsonMapper json;

    EvaluationQueue(EvaluationQueueMapper store, AnalysisJobPublisher bus, JsonMapper json) {
        this.store = store;
        this.bus = bus;
        this.json = json;
    }

    @EventListener
    public void onOriginalStored(OriginalVideoStored original) {
        enqueueIfReady(original.roundId());
    }

    /** 호출하는 쪽 트랜잭션 안에서 실행된다. 조건이 안 맞으면 아무것도 하지 않는다. */
    @Transactional
    public void enqueueIfReady(String roundId) {
        var ready = store.ready(roundId);
        if (ready == null || ready.transcriptId() == null) return;
        var job = new AnalysisJobPublisher.EvaluationJob(UUID.randomUUID(), UUID.randomUUID(), UUID.fromString(roundId),
            ready.revision(), 0, 0, UUID.fromString(ready.transcriptId()), ready.question(),
            AnalysisJobPublisher.QuestionCategory.valueOf(ready.category()), RUBRIC_VERSION);
        var wire = bus.wireJob(job);
        store.analyzing(roundId);
        store.job(job.jobId().toString(), roundId, job.inputRevision(), json.writeValueAsString(wire.path("payload_ref")));
        store.enqueue(job.eventId().toString(), job.jobId().toString(), roundId, json.writeValueAsString(wire));
    }

    @Scheduled(fixedDelay = 500)
    @Transactional
    public void dispatch() {
        var event = store.nextOutbox();
        if (event == null) return;
        try {
            bus.send(AnalysisBroker.JOBS, AnalysisBroker.EVALUATE, json.readTree(event.payload()));
        } catch (RuntimeException failed) {
            boolean terminal = event.attempts() >= 2;
            store.defer(event.id(), terminal ? "FAILED" : "PENDING", (1 << event.attempts()) * 2);
            if (terminal) store.failUnstarted(event.jobId());
            return;
        }
        store.sent(event.id());
    }

    @Scheduled(fixedDelay = 5000)
    public void expire() {
        store.expire();
    }
}
