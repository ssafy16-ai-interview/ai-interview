package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Raw;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Request;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import com.interviewcoach.worker.preparation.PostingAnalysisServiceTest.FakeChatModel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.json.JsonMapper;

import static com.interviewcoach.worker.preparation.PostingAnalysisServiceTest.POSTING;
import static org.assertj.core.api.Assertions.assertThat;

/** 검토 단계: 응답 검증, 점수순 선택, 실패·시간 초과 때 코드 검사만 거친 결과. */
class QuestionReviewTest {
    static final String REQ = PostingQuestionTypesTest.REQ;
    static final JsonMapper JSON = JsonMapper.builder().build();

    static String review(int id, int realistic, int distinct, int presupposition, String reason) {
        return "{\"id\":" + id + ",\"realistic\":" + realistic + ",\"relevant\":4,\"specific\":3,\"distinct\":" + distinct
            + ",\"open\":5,\"no_presupposition\":" + presupposition + ",\"respectful\":5,\"duplicate_of\":null,\"reason\":\""
            + reason + "\"}";
    }

    @Test
    void parsesScoresAndRejectsBadEntries() {
        String content = "```json\n{\"reviews\":[" + review(1, 5, 5, 5, "문제 없음") + "," + review(2, 3, 1, 5, "1번과 겹침")
            + "," + review(9, 5, 5, 5, "없는 번호") + "," + review(1, 4, 5, 5, "같은 번호")
            + ",{\"id\":3,\"realistic\":7,\"relevant\":4,\"specific\":3,\"distinct\":5,\"open\":5,\"no_presupposition\":5,\"respectful\":5}"
            + "]}\n```";
        QuestionReview.Ranking ranking = QuestionReview.parse(content, 3);

        assertThat(ranking.invalidEntries()).isEqualTo(3);
        assertThat(ranking.score(0)).isEqualTo(5 * 2 + 4 + 3);
        assertThat(ranking.rejected(1)).isTrue();
        assertThat(ranking.rejectReason(1)).isEqualTo("distinct");
        assertThat(ranking.reviewed()[2]).isFalse();
        assertThat(ranking.score(2)).isEqualTo(QuestionReview.NEUTRAL_SCORE);
        assertThat(QuestionReview.parse("검토할 수 없습니다", 3)).isNull();
        assertThat(QuestionReview.parse("{\"reviews\":[" + review(4, 5, 5, 5, "") + "]}", 3)).isNull();
    }

    @Test
    void selectsByScoreWithinTypeQuotasAndNeverPicksRejected() {
        QuestionPlan plan = QuestionPlan.of(List.of("intro", "personality"), 2);
        var screened = PostingAnalysisValidator.screen(new Raw("", List.of(), "", List.of(REQ), List.of(
            new Question("짧게 자기소개를 해 주세요.", "", "", "", "intro"),
            new Question("이 직무를 고른 계기를 말씀해 주세요.", "", "", "", "intro"),
            new Question("팀원과 의견이 달랐던 경험이 있다면 말씀해 주세요.", "", "", "", "personality"),
            new Question("실패에서 배운 점이 있다면 말씀해 주세요.", "", "", "", "personality"))),
            "백엔드 개발자", "", POSTING, "", false, plan, "m", "v2");
        QuestionReview.Ranking ranking = QuestionReview.parse("{\"reviews\":[" + review(1, 2, 5, 5, "뻔함") + ","
            + review(2, 5, 5, 5, "") + "," + review(3, 5, 5, 1, "경험 전제") + "," + review(4, 3, 5, 5, "") + "]}", 4);

        Result result = PostingAnalysisValidator.select(screened, plan, ranking);

        assertThat(result.questions()).extracting(Question::question)
            .containsExactly("이 직무를 고른 계기를 말씀해 주세요.", "실패에서 배운 점이 있다면 말씀해 주세요.");
        assertThat(result.drop_reasons()).containsEntry("review_no_presupposition", 1).containsEntry("over_quota", 1);
    }

    /** 생성 응답과 검토 응답을 차례로 돌려주는 가짜 모델. */
    static class TwoStepModel implements ChatModel {
        final String generation;
        final String review;
        final long reviewDelayMs;
        int calls;
        Prompt generationPrompt;
        Prompt reviewPrompt;

        TwoStepModel(String generation, String review, long reviewDelayMs) {
            this.generation = generation;
            this.review = review;
            this.reviewDelayMs = reviewDelayMs;
        }

        @Override
        public synchronized ChatResponse call(Prompt prompt) {
            calls++;
            if (calls == 1) {
                generationPrompt = prompt;
                return new FakeChatModel(generation).call(prompt);
            }
            reviewPrompt = prompt;
            if (reviewDelayMs > 0) {
                try {
                    Thread.sleep(reviewDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (review == null) throw new IllegalStateException("review down");
            return new FakeChatModel(review).call(prompt);
        }
    }

    static String generation() {
        return JSON.writeValueAsString(new Raw("", List.of(), "", List.of(REQ), List.of(
            new Question("짧게 자기소개를 해 주세요.", "", "", "", "intro"),
            new Question("이 직무를 고른 계기를 말씀해 주세요.", "", "", "", "intro"),
            new Question("API 설계 원칙을 설명해 주세요.", REQ, REQ, "", "job"))));
    }

    static Result analyze(TwoStepModel model, long reviewMaxMs, long deadline) {
        var service = new PostingAnalysisService(model, "m", PostingAnalysisService.PROMPT_VERSION,
            new QuestionReview(model), reviewMaxMs, Clock.fixed(Instant.ofEpochMilli(1_000_000), ZoneOffset.UTC));
        return service.analyze(new Request("백엔드 개발자", POSTING, "", null, deadline, "가상전자",
            List.of("intro", "job"), 2));
    }

    @Test
    void reviewsTextOnlyAndMarksTheResult() {
        var model = new TwoStepModel(generation(), "{\"reviews\":[" + review(1, 2, 5, 5, "뻔함") + ","
            + review(2, 5, 5, 5, "") + "," + review(3, 4, 5, 5, "") + "]}", 0);
        Result result = analyze(model, 5_000, 0);

        assertThat(result.review_status()).isEqualTo("REVIEWED");
        assertThat(result.review_prompt_version()).isEqualTo(QuestionReview.PROMPT_VERSION);
        assertThat(result.questions()).extracting(Question::question)
            .containsExactly("이 직무를 고른 계기를 말씀해 주세요.", "API 설계 원칙을 설명해 주세요.");
        assertThat(result.review_notes()).hasSize(3).filteredOn(n -> !n.selected()).singleElement()
            .satisfies(n -> assertThat(n.reason()).isEqualTo("뻔함"));
        UserMessage user = (UserMessage) model.reviewPrompt.getUserMessages().getFirst();
        assertThat(user.getMedia()).isEmpty();
        assertThat(user.getText()).contains("<company>\n가상전자").contains("이력서: 없음")
            .contains("3. [job] API 설계 원칙을 설명해 주세요.").doesNotContain("[우대사항]");
        // 생성 요청에는 검토가 고를 여분(+3)을 달라고 했다: 요청 2개 → 후보 5개
        assertThat(((UserMessage) model.generationPrompt.getUserMessages().getFirst()).getText())
            .contains("만들 질문: 모두 5개");
    }

    @Test
    void fallsBackToCodeChecksWhenTheReviewFailsIsLateOrUnreadable() {
        Result failed = analyze(new TwoStepModel(generation(), null, 0), 5_000, 0);
        assertThat(failed.review_status()).isEqualTo("FAILED");
        assertThat(failed.questions()).extracting(Question::question)
            .containsExactly("짧게 자기소개를 해 주세요.", "API 설계 원칙을 설명해 주세요.");

        Result late = analyze(new TwoStepModel(generation(), "{\"reviews\":[]}", 4_000), 3_100, 0);
        assertThat(late.review_status()).isEqualTo("TIMEOUT");
        assertThat(late.questions()).hasSize(2);

        Result unreadable = analyze(new TwoStepModel(generation(), "죄송합니다", 0), 5_000, 0);
        assertThat(unreadable.review_status()).isEqualTo("INVALID");
        assertThat(unreadable.questions()).hasSize(2);

        // api 기한까지 검토할 시간이 없으면 부르지 않는다
        var model = new TwoStepModel(generation(), "{}", 0);
        Result skipped = analyze(model, 5_000, 1_000_000 + 4_000);
        assertThat(skipped.review_status()).isEqualTo("SKIPPED");
        assertThat(model.calls).isEqualTo(1);
    }

    @Test
    void legacyRequestsAreNotReviewed() {
        var model = new TwoStepModel(generation(), "{}", 0);
        var service = new PostingAnalysisService(model, "m", PostingAnalysisService.PROMPT_VERSION,
            new QuestionReview(model), 5_000, Clock.systemUTC());
        Result result = service.analyze(new Request("", POSTING, "", null, 0));
        assertThat(result.review_status()).isEqualTo("OFF");
        assertThat(model.calls).isEqualTo(1);
    }

    @Test
    void reviewCandidatesArePlannedWithThreeSpares() {
        QuestionPlan plan = QuestionPlan.of(List.of("intro", "job"), 2);
        assertThat(plan.withSpares(false, true).count()).isEqualTo(5);
        assertThat(QuestionPlan.of(List.of("job"), 8).withSpares(false, true).count()).isEqualTo(QuestionPlan.MAX_CANDIDATES);
        assertThat(QuestionPlan.of(List.of("job"), 5, true).withSpares(true, true).count()).isEqualTo(6);
    }
}
