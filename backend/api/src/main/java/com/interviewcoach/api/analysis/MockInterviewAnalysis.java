package com.interviewcoach.api.analysis;

import com.interviewcoach.api.media.OriginalVideoStored;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
@Profile("mock-interview")
@EnableScheduling
class MockInterviewAnalysis {
    private final MockInterviewMapper store;
    private final AnalysisJobPublisher bus;
    private final JsonMapper json;

    MockInterviewAnalysis(MockInterviewMapper store, AnalysisJobPublisher bus, JsonMapper json) {
        this.store = store;
        this.bus = bus;
        this.json = json;
    }

    @EventListener
    public void onOriginalStored(OriginalVideoStored original) {
        var round = store.finalizing(original.roundId());
        // vision 조각 STT 전사가 들어온 라운드는 합성 전사 대신 실제 전사로 평가한다(EvaluationQueue)
        if (round == null || store.hasSttTranscript(original.roundId()) > 0) return;
        var transcript = UUID.randomUUID();
        var job = new AnalysisJobPublisher.EvaluationJob(UUID.randomUUID(), UUID.randomUUID(),
            UUID.fromString(original.roundId()), round.revision(), 0, 0, transcript, round.question(),
            AnalysisJobPublisher.QuestionCategory.valueOf(round.category()), "mock-v1");
        var wire = bus.wireJob(job);
        store.openTranscript(transcript.toString(), original.roundId());
        store.addSpan(UUID.randomUUID().toString(), transcript.toString(), original.roundId(),
            "모의 답변입니다. 먼저 문제의 원인을 정리했고, 팀원과 확인한 뒤 개선안을 검증했습니다.");
        store.finalizeTranscript(transcript.toString());
        store.analyzing(original.roundId());
        store.job(job.jobId().toString(), original.roundId(), job.inputRevision(), json.writeValueAsString(wire.path("payload_ref")));
        store.enqueue(job.eventId().toString(), job.jobId().toString(), original.roundId(), json.writeValueAsString(wire));
    }

    @Scheduled(fixedDelay = 1000)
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

    // 실제 ai-worker 와 같이 띄울 때 analysis.mock-worker.enabled=false 로 끈다(같은 큐를 나눠 받지 않게)
    @RabbitListener(queues = AnalysisBroker.EVALUATE, ackMode = "AUTO",
        autoStartup = "${analysis.mock-worker.enabled:true}")
    public void evaluate(Message message) {
        ObjectNode job;
        try {
            var parsed = json.readTree(message.getBody());
            if (!(parsed instanceof ObjectNode object) || parsed.path("schema_version").asInt() != 1
                || !AnalysisJobPublisher.LLM_EVALUATE.equals(parsed.path("stage").asString())) {
                throw new IllegalArgumentException("Malformed mock job");
            }
            job = object;
        } catch (RuntimeException invalid) {
            throw new AmqpRejectAndDontRequeueException("Invalid mock evaluation job");
        }
        String jobId = job.path("job_id").asString();
        String round = job.path("round_id").asString();
        int revision = job.path("input_revision").asInt();
        store.claim(jobId, round, revision);
        var lease = store.lease(jobId, round, revision);
        if (lease == null) return;

        var result = job.deepCopy();
        result.remove("payload_ref");
        result.put("event_id", UUID.nameUUIDFromBytes((jobId + ":mock-result:" + lease.token())
            .getBytes(StandardCharsets.UTF_8)).toString());
        result.put("attempt", lease.attempt()).put("lease_token", lease.token());
        String span = store.span(lease.transcriptId());
        if (span == null) {
            result.put("status", "FAILED").putObject("error").put("code", "TRANSCRIPT_NOT_FOUND").put("retryable", false);
        } else {
            result.put("status", "SUCCEEDED").put("model", "mock-local")
                .put("prompt_version", "mock-v1").put("rubric_version", "mock-v1");
            var feedback = result.putObject("result").put("summary", "모의 피드백입니다. 문제 확인과 개선안 검증을 순서대로 설명했어요.");
            feedback.putArray("strengths").add("모의 답변에서 검증 단계를 언급했어요.");
            var card = feedback.putArray("items").addObject().put("category", "VERBAL")
                .put("observation", "개선안을 검증했다고 말했어요.").put("explanation", "검증 방법이 나오면 과정을 더 잘 이해할 수 있어요.")
                .put("suggestion", "어떤 기준으로 개선 여부를 확인했는지 덧붙여 보세요.");
            card.putArray("source_span_ids").add(span);
            card.putArray("source_event_ids");
            String originalQuestion = job.path("payload_ref").path("question_text").asString();
            String followup = "개선안은 어떤 기준으로 검증했나요?";
            if (followup.equals(originalQuestion)) followup = "문제 원인을 확인할 때 팀원과 무엇을 비교했나요?";
            feedback.putArray("followup_candidates").addObject()
                .put("text", followup)
                .put("rationale", "모의 답변에 나온 검증 방법을 구체화합니다.")
                .putArray("source_span_ids").add(span);
        }
        try {
            bus.send(AnalysisBroker.RESULTS, AnalysisBroker.ANALYSIS_RESULTS, result);
        } catch (RuntimeException unavailable) {
            throw new AmqpRejectAndDontRequeueException("Mock result could not be published");
        }
    }
}
