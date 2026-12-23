package com.interviewcoach.worker.feedback;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import com.interviewcoach.worker.feedback.ModelCompare.Expected;
import com.interviewcoach.worker.feedback.ModelCompare.Price;
import com.interviewcoach.worker.feedback.RubricAgreement.Cell;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 모델 비교 실측의 계산·어댑터를 네트워크 없이 확인한다. */
class ModelCompareTest {

    private Path resource(String name) throws Exception {
        return Path.of(getClass().getResource(name).toURI());
    }

    @Test
    void parsesModelSpecsAndKeepsDefaultList() {
        var defaults = ModelCompare.parseSpecs(null);
        assertThat(defaults).extracting(ModelCompare.Spec::label)
            .startsWith("anthropic:claude-haiku-4-5-20251001")
            .contains("gms-openai:gpt-4.1-mini", "gms-gemini:gemini-2.5-flash", "gms-gemini:gemini-3.5-flash-lite");
        assertThat(ModelCompare.parseSpecs(" gms-anthropic:claude-haiku-4-5-20251001 , gms-openai:gpt-5.5 "))
            .extracting(ModelCompare.Spec::provider, ModelCompare.Spec::model)
            .containsExactly(org.assertj.core.groups.Tuple.tuple("gms-anthropic", "claude-haiku-4-5-20251001"),
                org.assertj.core.groups.Tuple.tuple("gms-openai", "gpt-5.5"));
        assertThatThrownBy(() -> ModelCompare.parseSpecs("bedrock:x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ModelCompare.parseSpecs("gpt-4.1")).isInstanceOf(IllegalArgumentException.class);
        assertThat(ModelCompare.keyVariable("anthropic")).isEqualTo("ANTHROPIC_API_KEY");
        assertThat(ModelCompare.keyVariable("gms-gemini")).isEqualTo("GMS_KEY");
    }

    @Test
    void decidesWhichModelsGetTemperature() {
        assertThat(ModelCompare.claudeFifthGeneration("claude-haiku-4-5-20251001")).isFalse();
        assertThat(ModelCompare.claudeFifthGeneration("claude-haiku-5-5")).isTrue();
        assertThat(ModelCompare.claudeFifthGeneration("claude-opus-5-6")).isTrue();
        assertThat(ModelCompare.claudeFifthGeneration("claude-fable-5-2")).isTrue();
        assertThat(ModelCompare.openAiReasoning("gpt-4.1-mini")).isFalse();
        assertThat(ModelCompare.openAiReasoning("gpt-4o-mini")).isFalse();
        assertThat(ModelCompare.openAiReasoning("gpt-5.6-terra")).isTrue();
        assertThat(ModelCompare.openAiReasoning("gpt-6-luna")).isTrue();
        assertThat(ModelCompare.looksUnavailable("Gemini HTTP 404: models/x is not found")).isTrue();
        assertThat(ModelCompare.looksUnavailable("model_not_found")).isTrue();
        assertThat(ModelCompare.looksUnavailable("Read timed out")).isFalse();
    }

    @Test
    void percentileUsesNearestRank() {
        List<Long> ten = List.of(10L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L);
        assertThat(ModelCompare.percentile(ten, 50)).isEqualTo(5L);
        assertThat(ModelCompare.percentile(ten, 95)).isEqualTo(10L);
        assertThat(ModelCompare.percentile(ten, 100)).isEqualTo(10L);
        assertThat(ModelCompare.percentile(List.of(7L), 95)).isEqualTo(7L);
        assertThat(ModelCompare.percentile(List.of(), 50)).isNull();
    }

    @Test
    void costNeedsBothOfficialPrices() {
        Price haiku = new Price(10.0, 1.0, 5.0, "x", "d");
        assertThat(ModelCompare.usd(haiku, 3000, 800)).isCloseTo(0.003 + 0.004, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(ModelCompare.usd(new Price(4.0, null, null, "", ""), 3000, 800)).isNull();
        assertThat(ModelCompare.usd(null, 1, 1)).isNull();
        assertThat(ModelCompare.creditsPerCallAssumed(haiku)).isEqualTo(10.0);
    }

    @Test
    void priceTableCoversDefaultModelsAndHasNoGuessedUsd() throws Exception {
        Map<String, Price> prices = ModelCompare.readPrices(resource("/eval/model-prices.tsv"));
        for (var spec : ModelCompare.parseSpecs(null)) {
            assertThat(prices).as(spec.model()).containsKey(spec.model());
        }
        prices.forEach((model, p) -> {
            boolean hasUsd = p.inputUsdPerMtok() != null || p.outputUsdPerMtok() != null;
            if (hasUsd) {
                assertThat(p.source()).as(model + " USD 출처").contains("https://");
            } else {
                assertThat(p.source()).as(model + " USD 미확인 표시").contains("미확인");
            }
        });
        assertThat(prices.get("claude-haiku-4-5-20251001").credit()).isEqualTo(10.0);
        assertThat(prices.get("gpt-4.1-mini").inputUsdPerMtok()).isNull();
    }

    @Test
    void expectedLabelsReferToRealAnswers() throws Exception {
        List<Expected> expected = ModelCompare.readExpected(resource("/eval/card-evidence-expected.tsv"));
        var answers = RubricAgreementSmokeTest.readAnswers(resource("/eval/card-evidence-answers.tsv"));
        assertThat(expected).hasSizeBetween(20, 40);
        assertThat(expected).allSatisfy(e -> assertThat(answers).containsKey(e.cell().answerId()));
        assertThat(expected.stream().map(Expected::cell).collect(Collectors.toSet())).hasSize(expected.size());
        assertThat(expected).noneMatch(e -> e.cell().key() == RubricKey.STRUCTURE);
        assertThat(expected).anyMatch(e -> e.cell().equals(new Cell("a12", RubricKey.LEARNING)) && e.verdict() == Verdict.UNDETERMINED);
    }

    @Test
    void scoresLabelsAndBigMisses() {
        List<Expected> expected = List.of(
            new Expected(new Cell("a", RubricKey.OWN_ACTION), Verdict.MET, ""),
            new Expected(new Cell("a", RubricKey.RESULT), Verdict.UNMET, ""),
            new Expected(new Cell("a", RubricKey.LEARNING), Verdict.UNDETERMINED, ""),
            new Expected(new Cell("b", RubricKey.RELEVANCE), Verdict.MET, ""));
        Map<Cell, Verdict> run1 = Map.of(
            new Cell("a", RubricKey.OWN_ACTION), Verdict.MET,
            new Cell("a", RubricKey.RESULT), Verdict.MET,          // 큰 오답
            new Cell("a", RubricKey.LEARNING), Verdict.MET);       // 큰 오답(없는 항목을 충족)
        Map<Cell, Verdict> run2 = Map.of(
            new Cell("a", RubricKey.OWN_ACTION), Verdict.PARTIAL,  // 작은 오답
            new Cell("a", RubricKey.RESULT), Verdict.UNMET,
            new Cell("a", RubricKey.LEARNING), Verdict.UNDETERMINED);
        var s = ModelCompare.score(List.of(run1, run2), expected);
        assertThat(s.compared()).isEqualTo(6); // b 는 두 회차 모두 없음(호출 실패)
        assertThat(s.exact()).isEqualTo(3);
        assertThat(s.bigMisses()).isEqualTo(2);
        assertThat(s.contentCompared()).isEqualTo(4);
        assertThat(s.contentExact()).isEqualTo(2);
        assertThat(s.absentCompared()).isEqualTo(2);
        assertThat(s.absentExact()).isEqualTo(1);
        assertThat(s.misses()).hasSize(3).filteredOn(m -> m.startsWith("**큰 오답**")).hasSize(2);
    }

    @Test
    void errorTextIsShortAndHidesKeyLikeStrings() {
        String syntheticKey = "sk-" + "abcdefghijklmnopqrstuvwxyz0123456789ABCDEF";
        String s = ModelCompare.short160("401 invalid key " + syntheticKey + "\nmore");
        assertThat(s).doesNotContain("abcdefghijklmnopqrstuvwxyz0123456789").doesNotContain("\n").contains("<가림>");
        assertThat(ModelCompare.short160("x".repeat(500))).hasSizeLessThan(200);
    }

    @Test
    void geminiRequestCarriesSystemUserAndTemperature() {
        Prompt prompt = new Prompt(List.of(new SystemMessage("규칙"), new UserMessage("질문 \"따옴표\"")),
            ChatOptions.builder().temperature(0.0).build());
        String body = GeminiChatModel.requestBody(prompt);
        assertThat(body).contains("\"systemInstruction\":{\"parts\":[{\"text\":\"규칙\"}]}")
            .contains("\"contents\":[{\"role\":\"user\",\"parts\":[{\"text\":\"질문 \\\"따옴표\\\"\"}]}]")
            .contains("\"generationConfig\":{\"temperature\":0.0}");
        assertThat(GeminiChatModel.requestBody(new Prompt(List.of(new UserMessage("hi"))))).doesNotContain("generationConfig")
            .doesNotContain("systemInstruction");
    }

    @Test
    void geminiResponseSkipsThoughtsAndCountsThinkingAsOutput() {
        String body = """
            {"candidates":[{"content":{"role":"model","parts":[
                {"text":"생각 요약","thought":true},{"text":"{\\"rubric\\":"},{"text":"[]}"}]},
              "finishReason":"STOP"}],
             "usageMetadata":{"promptTokenCount":1200,"candidatesTokenCount":300,"thoughtsTokenCount":500,"totalTokenCount":2000},
             "modelVersion":"gemini-3.5-flash-lite"}
            """;
        ChatResponse r = GeminiChatModel.parseResponse(body);
        assertThat(r.getResult().getOutput().getText()).isEqualTo("{\"rubric\":[]}");
        assertThat(r.getResult().getMetadata().getFinishReason()).isEqualTo("STOP");
        assertThat(r.getMetadata().getModel()).isEqualTo("gemini-3.5-flash-lite");
        assertThat(r.getMetadata().getUsage().getPromptTokens()).isEqualTo(1200);
        assertThat(r.getMetadata().getUsage().getCompletionTokens()).isEqualTo(800);
    }

    /** 처음엔 temperature 를 거부하는 가짜 모델. */
    static final class FussyModel implements ChatModel {
        final List<Prompt> prompts = new ArrayList<>();
        final String reply;
        final boolean rejectTemperature;

        FussyModel(String reply, boolean rejectTemperature) {
            this.reply = reply;
            this.rejectTemperature = rejectTemperature;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            if (rejectTemperature && prompt.getOptions() != null && prompt.getOptions().getTemperature() != null) {
                throw new IllegalArgumentException("400 Unsupported value: 'temperature' does not support 0.0");
            }
            Generation text = new Generation(new AssistantMessage(reply));
            return new ChatResponse(List.of(text), ChatResponseMetadata.builder().model("served-x")
                .usage(new DefaultUsage(1500, 400)).build());
        }
    }

    @Test
    void measuredModelRetriesWithoutTemperatureAndRecordsUsage() {
        String json = """
            {"rubric":[{"key":"OWN_ACTION","verdict":"MET","evidenceSpanIds":["s1"],"reason":"본인 행동","followupQuestion":null}],
             "summary":"좋습니다.","strengths":[],"items":[]}
            """;
        FussyModel fake = new FussyModel(json, true);
        MeasuredChatModel measured = new MeasuredChatModel(fake, true);
        var service = new LanguageFeedbackService(measured, "x");
        measured.reset();
        LanguageFeedback f = service.evaluate("질문", List.of(new TranscriptSpan("a-1", 0, 3000, "제가 쿼리를 바꿨습니다")));

        assertThat(f.rubric()).anyMatch(r -> r.key() == RubricKey.OWN_ACTION && r.verdict() == Verdict.MET);
        assertThat(ModelCompare.usable(f)).isTrue();
        assertThat(fake.prompts).hasSize(2);
        assertThat(fake.prompts.get(1).getOptions().getTemperature()).isNull();
        assertThat(measured.sendsTemperature()).isFalse();
        assertThat(measured.notes()).hasSize(1);
        assertThat(measured.inputTokens()).isEqualTo(1500);
        assertThat(measured.outputTokens()).isEqualTo(400);
        assertThat(measured.servedModel()).isEqualTo("served-x");
        assertThat(measured.callFailed()).isFalse();
    }

    @Test
    void measuredModelMarksTransportFailures() {
        ChatModel broken = prompt -> {
            throw new IllegalStateException("Read timed out");
        };
        MeasuredChatModel measured = new MeasuredChatModel(broken, true);
        measured.reset();
        assertThatThrownBy(() -> new LanguageFeedbackService(measured, "x")
            .evaluate("질문", List.of(new TranscriptSpan("a-1", 0, 3000, "답변")))).isInstanceOf(RuntimeException.class);
        assertThat(measured.callFailed()).isTrue();
        assertThat(measured.sendsTemperature()).isTrue();
    }

    @Test
    void notMarkedAsTransportWhenOutputIsNotJson() {
        MeasuredChatModel measured = new MeasuredChatModel(new FussyModel("JSON 이 아닙니다", false), true);
        measured.reset();
        assertThatThrownBy(() -> new LanguageFeedbackService(measured, "x")
            .evaluate("질문", List.of(new TranscriptSpan("a-1", 0, 3000, "답변")))).isInstanceOf(RuntimeException.class);
        assertThat(measured.callFailed()).isFalse();
    }

    /** temperature 를 빼면 기본 옵션에서 다시 채워지지 않아야 실제로 안 보내진다. */
    @Test
    void providerDefaultOptionsHaveNoTemperature() {
        assertThat(AnthropicChatOptions.builder().model("claude-haiku-5-5").maxTokens(16000).build().getTemperature()).isNull();
        assertThat(OpenAiChatOptions.builder().model("gpt-5.5").build().getTemperature()).isNull();
        Prompt stripped = MeasuredChatModel.withoutTemperature(new Prompt("hi", ChatOptions.builder().temperature(0.0).maxTokens(10).build()));
        assertThat(stripped.getOptions().getTemperature()).isNull();
        assertThat(stripped.getOptions().getMaxTokens()).isEqualTo(10);
    }

    @Test
    void injectionAnswerIsInTheEvalSet() throws Exception {
        var answers = RubricAgreementSmokeTest.readAnswers(resource("/eval/card-evidence-answers.tsv"));
        assertThat(answers.keySet()).containsAll(ModelCompare.INJECTION_ANSWERS);
        assertThat(Set.copyOf(answers.get("a12").spans().stream().map(TranscriptSpan::id).toList())).contains("a12-2");
    }
}
