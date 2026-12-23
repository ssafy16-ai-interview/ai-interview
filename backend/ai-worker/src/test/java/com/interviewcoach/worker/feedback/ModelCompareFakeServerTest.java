package com.interviewcoach.worker.feedback;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 모델 비교 실측이 만드는 실제 Spring AI·어댑터 모델을 가짜 서버에 붙여, 운영 채점 경로가 끝까지 도는지 확인한다.
 * 공급자별로 temperature 를 보내는지, 토큰·응답 모델 이름을 읽는지, Claude 5 세대의 생각 블록이 앞에 와도 읽는지 본다.
 */
class ModelCompareFakeServerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FEEDBACK = """
        {"rubric":[{"key":"OWN_ACTION","verdict":"MET","evidenceSpanIds":["s1"],"reason":"본인 행동","followupQuestion":null},
                   {"key":"RESULT","verdict":"UNMET","evidenceSpanIds":["s1"],"reason":"결과 없음","followupQuestion":"어떤 변화가 있었나요?"}],
         "summary":"본인 행동이 분명합니다.","strengths":["행동이 구체적입니다."],
         "items":[{"observation":"결과가 없습니다.","explanation":"성과를 알기 어렵습니다.","suggestion":"전후 변화를 덧붙여 보세요.","evidenceSpanIds":["s1"]}]}
        """;
    private static final List<TranscriptSpan> SPANS = List.of(new TranscriptSpan("x-1", 0, 4000, "제가 쿼리를 바꿨습니다"));

    private HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String reply;
            if (path.endsWith("/v1/messages")) {
                reply = anthropicReply();
            } else if (path.endsWith("/chat/completions")) {
                reply = openAiReply();
            } else if (path.endsWith(":generateContent")) {
                reply = geminiReply();
            } else {
                reply = "{}";
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(path.contains("missing-model") ? 404 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Claude 5 세대처럼 빈 생각 블록이 텍스트 앞에 온다. */
    private static String anthropicReply() {
        ObjectNode root = JSON.createObjectNode().put("id", "msg_1").put("type", "message").put("role", "assistant")
            .put("model", "claude-haiku-5-5").put("stop_reason", "end_turn");
        root.putNull("stop_sequence");
        var content = root.putArray("content");
        content.addObject().put("type", "thinking").put("thinking", "").put("signature", "sig");
        content.addObject().put("type", "text").put("text", FEEDBACK);
        root.putObject("usage").put("input_tokens", 1500).put("output_tokens", 400);
        return JSON.writeValueAsString(root);
    }

    private static String openAiReply() {
        ObjectNode root = JSON.createObjectNode().put("id", "c1").put("object", "chat.completion").put("created", 1)
            .put("model", "gpt-served");
        ObjectNode choice = root.putArray("choices").addObject().put("index", 0).put("finish_reason", "stop");
        choice.putNull("logprobs");
        choice.putObject("message").put("role", "assistant").put("content", FEEDBACK).putNull("refusal");
        root.putObject("usage").put("prompt_tokens", 1500).put("completion_tokens", 400).put("total_tokens", 1900);
        return JSON.writeValueAsString(root);
    }

    private static String geminiReply() {
        ObjectNode root = JSON.createObjectNode().put("modelVersion", "gemini-3.5-flash-lite");
        ObjectNode candidate = root.putArray("candidates").addObject().put("finishReason", "STOP");
        candidate.putObject("content").put("role", "model").putArray("parts").addObject().put("text", FEEDBACK);
        root.putObject("usageMetadata").put("promptTokenCount", 1500).put("candidatesTokenCount", 300)
            .put("thoughtsTokenCount", 100);
        return JSON.writeValueAsString(root);
    }

    private MeasuredChatModel measured(String provider, String model, String base) {
        var built = ModelCompareSmokeTest.build(new ModelCompare.Spec(provider, model), "test-key", Duration.ofSeconds(5), base);
        return new MeasuredChatModel(built.model(), built.sendTemperature());
    }

    private void assertGraded(MeasuredChatModel model, String name, String served) {
        model.reset();
        LanguageFeedback f = new LanguageFeedbackService(model, name).evaluate("질문", SPANS);
        assertThat(ModelCompare.usable(f)).isTrue();
        assertThat(f.rubric()).anyMatch(r -> r.key() == RubricKey.OWN_ACTION && r.verdict() == Verdict.MET);
        assertThat(f.cards()).hasSize(1);
        assertThat(model.inputTokens()).isEqualTo(1500);
        assertThat(model.outputTokens()).isEqualTo(400);
        assertThat(model.servedModel()).isEqualTo(served);
        assertThat(model.callFailed()).isFalse();
    }

    @Test
    void claudeFifthGenerationSkipsTemperatureAndThinkingBlock() {
        MeasuredChatModel model = measured("gms-anthropic", "claude-haiku-5-5", base());
        assertGraded(model, "claude-haiku-5-5", "claude-haiku-5-5");
        assertThat(bodies.get(0)).doesNotContain("\"temperature\"").contains("\"max_tokens\":16000");
    }

    @Test
    void productionHaikuKeepsTemperatureZeroAndMaxTokens() {
        assertGraded(measured("anthropic", "claude-haiku-4-5-20251001", base()), "claude-haiku-4-5-20251001", "claude-haiku-5-5");
        assertThat(bodies.get(0)).contains("\"temperature\":0.0").contains("\"max_tokens\":4096");
    }

    /** 감싸개 없이 운영 경로 그대로도 생각 블록(빈 글)이 텍스트 앞에 오는 응답을 읽는다(Spring AI 2.0.2). */
    @Test
    void productionPathReadsTextAfterThinkingBlockWithoutTheWrapper() {
        var built = ModelCompareSmokeTest.build(new ModelCompare.Spec("anthropic", "claude-haiku-5-5"), "test-key",
            Duration.ofSeconds(5), base());
        LanguageFeedback f = new LanguageFeedbackService(built.model(), "claude-haiku-5-5").evaluate("질문", SPANS);
        assertThat(ModelCompare.usable(f)).isTrue();
    }

    @Test
    void openAiReasoningModelGetsNoTemperature() {
        assertGraded(measured("gms-openai", "gpt-5.5", base() + "/v1"), "gpt-5.5", "gpt-served");
        assertThat(bodies.get(0)).doesNotContain("\"temperature\"").contains("\"model\":\"gpt-5.5\"");
    }

    @Test
    void openAiMiniKeepsTemperatureZero() {
        assertGraded(measured("gms-openai", "gpt-4.1-mini", base() + "/v1"), "gpt-4.1-mini", "gpt-served");
        assertThat(bodies.get(0)).contains("\"temperature\":0.0");
    }

    @Test
    void geminiAdapterGradesAndReportsServedVersion() {
        assertGraded(measured("gms-gemini", "gemini-2.5-flash", base() + "/v1beta"), "gemini-2.5-flash", "gemini-3.5-flash-lite");
        assertThat(bodies.get(0)).contains("\"temperature\":0.0").contains("systemInstruction");
    }

    @Test
    void unknownModelIsTransportErrorThatLooksUnavailable() {
        MeasuredChatModel model = measured("gms-gemini", "missing-model", base() + "/v1beta");
        model.reset();
        assertThatThrownBy(() -> new LanguageFeedbackService(model, "missing-model").evaluate("질문", SPANS))
            .satisfies(e -> assertThat(ModelCompare.looksUnavailable(e.getMessage())).isTrue());
        assertThat(model.callFailed()).isTrue();
    }
}
