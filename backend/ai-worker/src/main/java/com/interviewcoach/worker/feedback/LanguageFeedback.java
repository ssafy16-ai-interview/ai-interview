package com.interviewcoach.worker.feedback;

import com.interviewcoach.common.speech.SpeechMetrics;

import java.util.List;

/**
 * 검증을 마친 언어 피드백. reports·feedback_items·evidence·followup_candidates 로 저장할 재료다.
 *
 * @param followup 우선순위가 가장 높은 미충족(없으면 부분) 항목의 꼬리질문. 고를 항목이 없으면 null
 */
public record LanguageFeedback(String rubricVersion, String promptVersion, String model,
                               List<RubricResult> rubric, String summary, List<String> strengths,
                               List<Card> cards, Followup followup, SpeechMetrics metrics) {

    public enum Verdict { MET, PARTIAL, UNMET, UNDETERMINED }

    public record RubricResult(RubricKey key, Verdict verdict, List<String> evidenceSpanIds, String reason) {
    }

    /** priority 는 1부터, 코드가 매긴다. evidence 는 입력에 있던 span 만 남는다. */
    public record Card(int priority, String observation, String explanation, String suggestion,
                       List<TranscriptSpan> evidence) {
    }

    public record Followup(RubricKey target, String text, String rationale) {
    }
}
