package com.interviewcoach.worker.feedback;

/**
 * 평가 기준 A-1 경험 질문(experience-v1) 항목. 선언 순서가 꼬리질문 우선순위다.
 * 우선순위는 평가 기준 A-3 의 예시를 따른 [임시] 값이다(팀 결정 TODO).
 */
public enum RubricKey {
    OWN_ACTION("본인 행동", "\"우리\"가 아니라 본인이 한 일이 구체적이다"),
    RESULT("결과", "결과나 변화가 드러난다(수치가 있으면 더 좋음)"),
    SITUATION_TASK("상황·과제", "언제, 어떤 상황에서 무엇을 해결해야 했는지 드러난다"),
    LEARNING("배운 점·연결", "배운 점이나 지원 직무와의 연결이 있다"),
    STRUCTURE("구조", "결론 → 근거 순서 등 듣는 사람이 따라가기 쉽다"),
    RELEVANCE("질문 관련성", "질문이 묻는 경험을 답했다");

    public static final String VERSION = "experience-v1";

    private final String label;
    private final String criterion;

    RubricKey(String label, String criterion) {
        this.label = label;
        this.criterion = criterion;
    }

    public String label() {
        return label;
    }

    public String criterion() {
        return criterion;
    }
}
