package com.interviewcoach.worker.preparation;

import java.util.List;
import java.util.Map;

/**
 * api ↔ ai-worker 공고 분석 요청·응답(RabbitMQ request-reply 본문). 이름은 api 의 PostingAnalysis 와 같아야 한다.
 * 이미지·글은 메시지로만 오가고 어디에도 저장하지 않는다.
 */
public final class PostingAnalysisMessages {
    private PostingAnalysisMessages() {
    }

    /**
     * images 는 base64 PNG·JPEG. deadline_epoch_ms 가 지난 요청은 api 가 이미 포기했으므로 모델을 부르지 않는다.
     * company·question_types·question_count 가 없으면 예전처럼 직무 질문 3개를 만든다({@link QuestionPlan#from}).
     */
    public record Request(String role, String posting_text, String resume_text, List<String> images,
                          long deadline_epoch_ms, String company, List<String> question_types,
                          Integer question_count) {

        public Request(String role, String posting_text, String resume_text, List<String> images,
                       long deadline_epoch_ms) {
            this(role, posting_text, resume_text, images, deadline_epoch_ms, null, null, null);
        }
    }

    /** type 은 {@link QuestionPlan.Type} 의 code. requirement·evidence 는 직무 질문만 반드시 있다. */
    public record Question(String question, String requirement, String evidence, String resume_evidence,
                           String type) {

        public Question(String question, String requirement, String evidence, String resume_evidence) {
            this(question, requirement, evidence, resume_evidence, null);
        }
    }

    /**
     * status: OK 또는 FAILED. FAILED 면 error_code 만 의미가 있다.
     * posting_text 는 이미지에서 옮긴 글(이미지가 없으면 빈 문자열)이다. dropped_* 는 검증에서 버린 개수,
     * drop_reasons 는 버린 질문의 이유별 개수다(측정 리포트용, 질문 글은 담지 않는다).
     */
    public record Result(String status, String error_code, String posting_text, List<String> roles, String role,
                         List<String> requirements, List<Question> questions, int dropped_requirements,
                         int dropped_questions, String model, String prompt_version, Map<String, Integer> drop_reasons) {

        public Result(String status, String error_code, String posting_text, List<String> roles, String role,
                      List<String> requirements, List<Question> questions, int dropped_requirements,
                      int dropped_questions, String model, String prompt_version) {
            this(status, error_code, posting_text, roles, role, requirements, questions, dropped_requirements,
                dropped_questions, model, prompt_version, Map.of());
        }

        static Result failed(String code) {
            return new Result("FAILED", code, "", List.of(), "", List.of(), List.of(), 0, 0, null, null);
        }
    }

    /** 모델이 돌려준 날것. 그대로 믿지 않고 {@link PostingAnalysisValidator} 가 거른다. */
    public record Raw(String posting_text, List<String> roles, String role, List<String> requirements,
                      List<Question> questions) {
    }
}
