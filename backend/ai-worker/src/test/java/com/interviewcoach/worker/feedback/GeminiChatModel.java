package com.interviewcoach.worker.feedback;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 비교 실측 전용 Gemini generateContent 어댑터(GMS 프록시). Spring AI 2.0.2 의존성에 Gemini 모델이 없고,
 * GMS 는 OpenAI 호환 경로에서 Gemini 의 Bearer 인증을 거부해서 네이티브 API 를 JDK HttpClient 로 부른다.
 * 키는 x-goog-api-key 헤더로만 보내고 오류 문구에 넣지 않는다.
 */
class GeminiChatModel implements ChatModel {

    static final String GMS_BASE = "https://gms.ssafy.io/gmsapi/generativelanguage.googleapis.com/v1beta";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final Duration timeout;

    GeminiChatModel(String baseUrl, String apiKey, String model, Duration timeout) {
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.timeout = timeout;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/models/" + model + ":generateContent"))
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .header("x-goog-api-key", apiKey)
            .POST(HttpRequest.BodyPublishers.ofString(requestBody(prompt), StandardCharsets.UTF_8))
            .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Gemini 호출 실패: " + e.getClass().getSimpleName() + " " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Gemini 호출 중단", e);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Gemini HTTP " + response.statusCode() + ": " + ModelCompare.short160(response.body()));
        }
        return parseResponse(response.body());
    }

    /** system 메시지는 systemInstruction, 나머지는 contents(user/model) 로 옮긴다. temperature·maxTokens 는 있을 때만. */
    static String requestBody(Prompt prompt) {
        ObjectNode root = JSON.createObjectNode();
        StringBuilder system = new StringBuilder();
        ArrayNode contents = root.putArray("contents");
        for (Message m : prompt.getInstructions()) {
            if (m.getMessageType() == MessageType.SYSTEM) {
                system.append(system.isEmpty() ? "" : "\n\n").append(m.getText());
                continue;
            }
            ObjectNode content = contents.addObject();
            content.put("role", m.getMessageType() == MessageType.ASSISTANT ? "model" : "user");
            content.putArray("parts").addObject().put("text", m.getText());
        }
        if (!system.isEmpty()) {
            root.putObject("systemInstruction").putArray("parts").addObject().put("text", system.toString());
        }
        ChatOptions options = prompt.getOptions();
        if (options != null && (options.getTemperature() != null || options.getMaxTokens() != null)) {
            ObjectNode config = root.putObject("generationConfig");
            if (options.getTemperature() != null) {
                config.put("temperature", options.getTemperature());
            }
            if (options.getMaxTokens() != null) {
                config.put("maxOutputTokens", options.getMaxTokens());
            }
        }
        return JSON.writeValueAsString(root);
    }

    /**
     * 첫 후보의 텍스트 조각을 잇는다. thought=true 조각(생각 요약)은 뺀다.
     * 출력 토큰 = candidatesTokenCount + thoughtsTokenCount (Gemini 는 생각 토큰도 출력으로 과금한다).
     * 메타데이터 model 에는 요청 이름이 아니라 응답의 modelVersion 을 넣는다.
     */
    static ChatResponse parseResponse(String body) {
        JsonNode root = JSON.readTree(body);
        JsonNode candidate = root.path("candidates").path(0);
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (part.path("thought").asBoolean(false)) {
                continue;
            }
            text.append(part.path("text").asString(""));
        }
        JsonNode usage = root.path("usageMetadata");
        int prompt = usage.path("promptTokenCount").asInt(0);
        int candidates = usage.path("candidatesTokenCount").asInt(0);
        int thoughts = usage.path("thoughtsTokenCount").asInt(0);
        Map<String, Object> nativeUsage = new LinkedHashMap<>();
        nativeUsage.put("promptTokenCount", prompt);
        nativeUsage.put("candidatesTokenCount", candidates);
        nativeUsage.put("thoughtsTokenCount", thoughts);
        String finish = candidate.path("finishReason").asString("");
        Generation generation = new Generation(new AssistantMessage(text.toString()),
            ChatGenerationMetadata.builder().finishReason(finish).build());
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
            .model(root.path("modelVersion").asString(""))
            .usage(new DefaultUsage(prompt, candidates + thoughts, prompt + candidates + thoughts, nativeUsage))
            .build();
        return new ChatResponse(List.of(generation), metadata);
    }

    @Override
    public ChatOptions getOptions() {
        return ChatOptions.builder().model(model).build();
    }
}
