package com.interviewcoach.worker.feedback;

import java.util.List;

/**
 * LLM 이 돌려주는 날것의 응답. 그대로 믿지 않고 {@link FeedbackValidator} 가 걸러서 쓴다.
 * 시각·횟수·우선순위는 여기에 없다. 코드가 정한다(AGENTS.md 2절).
 */
public record LlmFeedback(List<Rubric> rubric, String summary, List<String> strengths, List<Item> items) {

    /** 평가 항목 하나의 판정. followupQuestion 은 충족이 아닐 때만 쓴다. */
    public record Rubric(String key, String verdict, List<String> evidenceSpanIds, String reason,
                         String followupQuestion) {
    }

    /** 고칠 점 카드 하나(feedback_items 의 VERBAL). */
    public record Item(String observation, String explanation, String suggestion, List<String> evidenceSpanIds) {
    }
}
