package com.interviewcoach.worker.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.interviewcoach.worker.feedback.TranscriptSpan;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.AnthropicSetup;
import org.springframework.mock.env.MockEnvironment;

/** 답변 채점만 EVALUATE_MODEL 로 부르고, Claude 5 세대에는 temperature 없이 max_tokens 16000 을 보내는지 가짜 서버로 확인한다. */
class EvaluateModelConfigTest {
    private static final String REPLY = """
        {"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-5-6",
         "content":[{"type":"thinking","thinking":"","signature":"sig"},{"type":"text","text":"{}"}],
         "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}
        """;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = REPLY.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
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

    private AnthropicChatModel shared() {
        return AnthropicChatModel.builder()
            .anthropicClient(AnthropicSetup.setupSyncClient(base(), "test-key", Duration.ofSeconds(5), 0, null, Map.of()))
            .options(AnthropicChatOptions.builder().model("claude-haiku-4-5-20251001").maxTokens(4096).build())
            .build();
    }

    private MockEnvironment environment(String evaluateModel) {
        return new MockEnvironment()
            .withProperty("spring.ai.model.chat", "anthropic")
            .withProperty("spring.ai.anthropic.chat.model", "claude-haiku-4-5-20251001")
            .withProperty("spring.ai.anthropic.base-url", base())
            .withProperty("spring.ai.anthropic.api-key", "test-key")
            .withProperty("worker.evaluate.model", evaluateModel);
    }

    private static final List<TranscriptSpan> SPANS = List.of(new TranscriptSpan("s1", 0, 5_000, "저는 직접 고쳤습니다"));

    @Test
    void evaluationUsesItsOwnModelWithoutTemperature() {
        var service = new WorkerMessagingConfig().languageFeedbackService(shared(), environment("claude-sonnet-5-6"));
        var feedback = service.evaluate("질문", SPANS);

        assertThat(feedback.model()).isEqualTo("claude-sonnet-5-6");
        assertThat(requests).hasSize(1);
        assertThat(requests.get(0)).contains("\"model\":\"claude-sonnet-5-6\"").contains("\"max_tokens\":16000")
            .doesNotContain("temperature");
    }

    @Test
    void blankEvaluateModelKeepsTheSharedModelAndTemperatureZero() {
        var service = new WorkerMessagingConfig().languageFeedbackService(shared(), environment(""));
        var feedback = service.evaluate("질문", SPANS);

        assertThat(feedback.model()).isEqualTo("claude-haiku-4-5-20251001");
        assertThat(requests.get(0)).contains("\"model\":\"claude-haiku-4-5-20251001\"").contains("\"temperature\":0.0");
    }
}
