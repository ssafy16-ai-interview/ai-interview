package com.interviewcoach.worker.feedback;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LanguageFeedbackServiceTest {

    /** 외부 호출 없이 정해진 JSON 을 돌려주고, 받은 프롬프트를 기록한다. */
    static class FakeChatModel implements ChatModel {
        final List<Prompt> prompts = new ArrayList<>();
        final String reply;

        FakeChatModel(String reply) {
            this.reply = reply;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
        }
    }

    private final List<TranscriptSpan> spans = List.of(
        new TranscriptSpan("s1", 0, 6000, "음 저는 팀 프로젝트에서 배포 자동화를 맡았습니다"),
        new TranscriptSpan("s2", 6000, 12000, "덕분에 배포 시간이 줄었습니다"));

    @Test
    void sendsCodeMetricsAndReturnsValidatedFeedback() {
        String json = """
            {"rubric":[{"key":"OWN_ACTION","verdict":"MET","evidenceSpanIds":["s1"],"reason":"배포 자동화","followupQuestion":null},
                       {"key":"RESULT","verdict":"PARTIAL","evidenceSpanIds":["s2"],"reason":"수치 없음","followupQuestion":"배포 시간이 얼마나 줄었나요?"}],
             "summary":"본인 역할이 분명합니다.","strengths":["역할이 분명함"],
             "items":[{"observation":"결과에 수치가 없습니다","explanation":"성과 크기를 알기 어렵습니다","suggestion":"전후 수치를 덧붙여 보세요","evidenceSpanIds":["s2"]}]}
            """;
        FakeChatModel fake = new FakeChatModel(json);
        LanguageFeedback f = new LanguageFeedbackService(fake, "gpt-test").evaluate("협업 경험을 말해 주세요", spans);

        String sent = fake.prompts.get(0).getContents();
        assertThat(sent).contains("[s1]").contains("군말: 1회").contains("OWN_ACTION");
        assertThat(f.followup().target()).isEqualTo(RubricKey.RESULT);
        assertThat(f.cards()).hasSize(1);
        assertThat(f.cards().get(0).evidence().get(0).startMs()).isEqualTo(6000);
        assertThat(f.promptVersion()).isEqualTo(LanguageFeedbackService.PROMPT_VERSION);
        assertThat(f.model()).isEqualTo("gpt-test");
    }

    @Test
    void emptyTranscriptDoesNotCallLlm() {
        FakeChatModel fake = new FakeChatModel("{}");
        LanguageFeedback f = new LanguageFeedbackService(fake, "m").evaluate("질문", List.of());
        assertThat(fake.prompts).isEmpty();
        assertThat(f.metrics().syllablesPerMin()).isNull();
    }
}
