package com.interviewcoach.worker.preparation;

import java.util.List;

/**
 * api ↔ ai-worker 공고 분석 요청·응답(RabbitMQ request-reply 본문). 이름은 api 의 PostingAnalysis 와 같아야 한다.
 * 이미지·글은 메시지로만 오가고 어디에도 저장하지 않는다.
 */
public final class PostingAnalysisMessages {
    private PostingAnalysisMessages() {
    }

    /** images 는 base64 PNG·JPEG. deadline_epoch_ms 가 지난 요청은 api 가 이미 포기했으므로 모델을 부르지 않는다. */
    public record Request(String role, String posting_text, String resume_text, List<String> images,
                          long deadline_epoch_ms) {
    }

    public record Question(String question, String requirement, String evidence, String resume_evidence) {
    }

    /**
     * status: OK 또는 FAILED. FAILED 면 error_code 만 의미가 있다.
     * posting_text 는 이미지에서 옮긴 글(이미지가 없으면 빈 문자열)이다. dropped_* 는 검증에서 버린 개수다.
     */
    public record Result(String status, String error_code, String posting_text, List<String> roles, String role,
                         List<String> requirements, List<Question> questions, int dropped_requirements,
                         int dropped_questions, String model, String prompt_version) {

        static Result failed(String code) {
            return new Result("FAILED", code, "", List.of(), "", List.of(), List.of(), 0, 0, null, null);
        }
    }

    /** 모델이 돌려준 날것. 그대로 믿지 않고 {@link PostingAnalysisValidator} 가 거른다. */
    public record Raw(String posting_text, List<String> roles, String role, List<String> requirements,
                      List<Question> questions) {
    }
}
