package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.LanguageFeedback;
import com.interviewcoach.worker.feedback.TranscriptSpan;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisJob;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * LLM_EVALUATE 작업 하나 → 결과 메시지 하나. 어떤 실패도 예외로 새지 않고 FAILED 결과가 된다
 * (listener 가 예외로 NACK 하면 같은 메시지가 끝없이 다시 오므로, 재시도 판단은 api 의 retryable 처리에 맡긴다).
 *
 * 전사를 어디서 읽을지(api DB 조회 vs 내부 API)는 아직 팀 결정 전이라 {@code transcripts} 로 받는다.
 * RabbitMQ listener·claim 호출은 이 클래스 밖에서 붙인다.
 */
public class EvaluateJobHandler {

    /** 입력이 잘못됐다. 다시 보내도 같다. */
    public static final String INVALID_PAYLOAD = "INVALID_PAYLOAD";
    /** 전사 판이 없다. api 가 FINAL 전사를 만든 뒤 보내는 것이 전제라 재시도하지 않는다. */
    public static final String TRANSCRIPT_NOT_FOUND = "TRANSCRIPT_NOT_FOUND";
    /** 전사 읽기 자체가 실패했다(DB·네트워크). 일시 장애로 보고 재시도한다. */
    public static final String TRANSCRIPT_LOAD_FAILED = "TRANSCRIPT_LOAD_FAILED";
    /** LLM 호출·응답 처리 실패. 시간 초과·429 가 대부분이라 재시도한다(api 상한 2회). */
    public static final String LLM_CALL_FAILED = "LLM_CALL_FAILED";

    private static final Logger log = LoggerFactory.getLogger(EvaluateJobHandler.class);

    private final Function<String, Optional<List<TranscriptSpan>>> transcripts;
    private final BiFunction<String, List<TranscriptSpan>, LanguageFeedback> evaluator;

    /**
     * @param transcripts transcript_revision_id → 그 판의 발화(없으면 empty)
     * @param evaluator   보통 {@code LanguageFeedbackService::evaluate}
     */
    public EvaluateJobHandler(Function<String, Optional<List<TranscriptSpan>>> transcripts,
                              BiFunction<String, List<TranscriptSpan>, LanguageFeedback> evaluator) {
        this.transcripts = transcripts;
        this.evaluator = evaluator;
    }

    public AnalysisResult handle(AnalysisJob job) {
        if (job.schemaVersion() != AnalysisMessages.SCHEMA_VERSION
            || !AnalysisMessages.LLM_EVALUATE.equals(job.stage())) {
            // 이 큐로 올 수 없는 메시지. 결과의 stage 는 받은 값을 그대로 돌려준다
            return AnalysisMessages.failed(job, INVALID_PAYLOAD, false);
        }
        String revisionId = text(job, "transcript_revision_id");
        String question = text(job, "question_text");
        if (revisionId == null || question == null) {
            return AnalysisMessages.failed(job, INVALID_PAYLOAD, false);
        }
        Optional<List<TranscriptSpan>> spans;
        try {
            spans = transcripts.apply(revisionId);
        } catch (RuntimeException e) {
            log.warn("전사 읽기 실패 job={} revision={}", job.jobId(), revisionId, e);
            return AnalysisMessages.failed(job, TRANSCRIPT_LOAD_FAILED, true);
        }
        if (spans.isEmpty()) {
            return AnalysisMessages.failed(job, TRANSCRIPT_NOT_FOUND, false);
        }
        LanguageFeedback feedback;
        try {
            feedback = evaluator.apply(question, spans.get());
        } catch (RuntimeException e) {
            // 예외 메시지에 전사 원문이 섞일 수 있어 종류만 남긴다
            log.warn("LLM 평가 실패 job={} attempt={} cause={}", job.jobId(), job.attempt(), e.getClass().getName());
            return AnalysisMessages.failed(job, LLM_CALL_FAILED, true);
        }
        return AnalysisMessages.succeeded(job, feedback);
    }

    private static String text(AnalysisJob job, String key) {
        Object v = job.payloadRef() == null ? null : job.payloadRef().get(key);
        return v instanceof String s && !s.isBlank() ? s : null;
    }
}
