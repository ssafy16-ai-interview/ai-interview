package com.interviewcoach.worker.feedback;

import com.interviewcoach.common.speech.SpeechMetrics;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FeedbackValidatorTest {

    private final List<TranscriptSpan> spans = List.of(
        new TranscriptSpan("s1", 0, 5000, "팀 프로젝트에서 배포를 맡았습니다"),
        new TranscriptSpan("s2", 5000, 9000, "결과적으로 잘 끝났습니다"));

    private LanguageFeedback validate(LlmFeedback raw) {
        return FeedbackValidator.validate(raw, spans, SpeechMetrics.of(spans), "p", "m", "협업 경험을 말해 주세요.");
    }

    @Test
    void dropsUnknownSpanIdsAndMarksVerdictWithoutEvidenceUndetermined() {
        LlmFeedback raw = new LlmFeedback(List.of(
            new LlmFeedback.Rubric("own_action", "MET", List.of("s1", "fake"), "배포 담당", null),
            new LlmFeedback.Rubric("RESULT", "UNMET", List.of("made-up"), "결과 수치 없음", "몇 % 줄었나요?")),
            "요약", List.of("구체적"), List.of());
        LanguageFeedback f = validate(raw);
        var own = f.rubric().stream().filter(r -> r.key() == RubricKey.OWN_ACTION).findFirst().orElseThrow();
        var result = f.rubric().stream().filter(r -> r.key() == RubricKey.RESULT).findFirst().orElseThrow();
        assertThat(own.verdict()).isEqualTo(Verdict.MET);
        assertThat(own.evidenceSpanIds()).containsExactly("s1");
        assertThat(result.verdict()).isEqualTo(Verdict.UNDETERMINED);
        assertThat(f.rubric()).hasSize(RubricKey.values().length);
    }

    @Test
    void missingAndUnknownKeysBecomeUndeterminedOrDropped() {
        LanguageFeedback f = validate(new LlmFeedback(List.of(
            new LlmFeedback.Rubric("EMOTION", "MET", List.of("s1"), "", null)), "", null, null));
        assertThat(f.rubric()).allMatch(r -> r.verdict() == Verdict.UNDETERMINED);
        assertThat(validate(null).rubric()).allMatch(r -> r.verdict() == Verdict.UNDETERMINED);
    }

    @Test
    void followupTargetsHighestPriorityUnmetThenPartial() {
        LanguageFeedback f = validate(new LlmFeedback(List.of(
            new LlmFeedback.Rubric("STRUCTURE", "UNMET", List.of("s1"), "", "결론부터 다시 말해 주시겠어요?"),
            new LlmFeedback.Rubric("RESULT", "UNMET", List.of("s2"), "", "결과를 수치로 말해 주시겠어요?"),
            new LlmFeedback.Rubric("OWN_ACTION", "PARTIAL", List.of("s1"), "", "직접 한 일은요?")),
            "", List.of(), List.of()));
        assertThat(f.followup().target()).isEqualTo(RubricKey.RESULT); // UNMET 이 PARTIAL 보다 먼저, RESULT > STRUCTURE
        assertThat(f.followup().text()).contains("수치");
    }

    @Test
    void noFollowupWhenEverythingMet() {
        LanguageFeedback f = validate(new LlmFeedback(List.of(
            new LlmFeedback.Rubric("RESULT", "MET", List.of("s2"), "", "불필요한 질문")), "", List.of(), List.of()));
        assertThat(f.followup()).isNull();
    }

    @Test
    void cardsNeedAllFieldsGetCodePriorityAndRealEvidence() {
        LanguageFeedback f = validate(new LlmFeedback(List.of(), "", List.of(), List.of(
            new LlmFeedback.Item("관찰", "", "제안", List.of("s1")),          // 설명이 비어서 버림
            new LlmFeedback.Item("결과 수치 없음", "설득력", "수치를 덧붙이기", List.of("s2", "x")),
            new LlmFeedback.Item("a", "b", "c", null))));
        assertThat(f.cards()).hasSize(2);
        assertThat(f.cards().get(0).priority()).isEqualTo(1);
        assertThat(f.cards().get(0).evidence()).extracting(TranscriptSpan::id).containsExactly("s2");
        assertThat(f.cards().get(1).priority()).isEqualTo(2);
    }
}
