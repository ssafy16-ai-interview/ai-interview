package com.interviewcoach.worker.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.mock.env.MockEnvironment;

/** 공고 분석만 공용 제한(25초)과 다른 호출 제한을 쓰는지, 가짜 Anthropic 서버의 늦은 응답으로 확인한다. */
class PreparationTimeoutTest {
    private static final String REPLY = """
        {"id":"msg_1","type":"message","role":"assistant","model":"claude-haiku-4-5-20251001",
         "content":[{"type":"text","text":"ok"}],"stop_reason":"end_turn","stop_sequence":null,
         "usage":{"input_tokens":1,"output_tokens":1}}
        """;
    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(1_500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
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

    private MockEnvironment environment() {
        return new MockEnvironment()
            .withProperty("spring.ai.anthropic.base-url", "http://127.0.0.1:" + server.getAddress().getPort())
            .withProperty("spring.ai.anthropic.api-key", "test-key");
    }

    private AnthropicChatModel shared() {
        // 공용 모델 흉내: 제한이 짧은 클라이언트. 공고 분석 모델은 이 클라이언트를 쓰지 않아야 한다.
        return AnthropicChatModel.builder()
            .anthropicClient(org.springframework.ai.anthropic.AnthropicSetup.setupSyncClient(
                "http://127.0.0.1:" + server.getAddress().getPort(), "test-key", Duration.ofMillis(500), 0, null, java.util.Map.of()))
            .options(AnthropicChatOptions.builder().model("claude-haiku-4-5-20251001").maxTokens(16).build())
            .build();
    }

    @Test
    void generationModelWaitsLongerThanTheSharedClient() {
        AnthropicChatModel shared = shared();
        assertThatThrownBy(() -> shared.call(new Prompt("hi"))).isInstanceOf(RuntimeException.class);

        var generation = PreparationConfig.generationModel(shared, environment(), Duration.ofSeconds(5));
        assertThat(generation).isNotSameAs(shared);
        assertThat(generation.call(new Prompt("hi")).getResult().getOutput().getText()).isEqualTo("ok");
    }

    @Test
    void generationModelStillStopsAtItsOwnLimit() {
        var generation = PreparationConfig.generationModel(shared(), environment(), Duration.ofMillis(500));
        assertThatThrownBy(() -> generation.call(new Prompt("hi"))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void budgetFitsInsideTheApiWait() {
        // api 는 35초 기다린다(preparation.analysis.reply-timeout-ms). 시작 조건이 그 안이어야 답이 늦지 않는다.
        assertThat(PostingAnalysisListener.REQUIRED_MS).isEqualTo(31_000).isLessThan(35_000);
    }
}
