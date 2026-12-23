package com.interviewcoach.worker.feedback;

import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayList;
import java.util.List;

/**
 * 비교 실측용 ChatModel 감싸개. 운영 {@link LanguageFeedbackService} 는 그대로 두고, 모델 사이 차이만 여기서 맞춘다.
 * <ul>
 *   <li>응답의 토큰 사용량과 실제로 응답한 모델 이름을 기록한다.</li>
 *   <li>모델 호출 자체가 실패했는지(전송 오류) 기록한다. 호출은 됐는데 evaluate 가 실패하면 출력 무효다.</li>
 *   <li>temperature 를 받지 않는 모델이면 서비스가 넣은 temperature 0 을 뺀다. 미리 모르는 모델이 temperature 로
 *       거부하면 한 번만 빼고 다시 보내고, 이후 호출에서도 뺀다.</li>
 * </ul>
 * 모델 하나당 한 개를 만들고 한 스레드에서 차례로 부른다.
 */
class MeasuredChatModel implements ChatModel {

    private final ChatModel delegate;
    private boolean sendTemperature;
    private final List<String> notes = new ArrayList<>();

    private long inputTokens;
    private long outputTokens;
    private String servedModel;
    private boolean callFailed;

    MeasuredChatModel(ChatModel delegate, boolean sendTemperature) {
        this.delegate = delegate;
        this.sendTemperature = sendTemperature;
    }

    /** evaluate 한 번 전에 부른다. */
    void reset() {
        inputTokens = 0;
        outputTokens = 0;
        servedModel = null;
        callFailed = false;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        ChatResponse response;
        try {
            response = delegate.call(sendTemperature ? prompt : withoutTemperature(prompt));
        } catch (RuntimeException e) {
            if (!sendTemperature || !ModelCompare.mentionsTemperature(e.getMessage())) {
                callFailed = true;
                throw e;
            }
            sendTemperature = false;
            notes.add("temperature 0 이 거부되어(" + ModelCompare.short160(e.getMessage()) + ") 이후 temperature 를 보내지 않음");
            try {
                response = delegate.call(withoutTemperature(prompt));
            } catch (RuntimeException again) {
                callFailed = true;
                throw again;
            }
        }
        record(response);
        return response;
    }

    private void record(ChatResponse response) {
        if (response == null || response.getMetadata() == null) {
            return;
        }
        Usage usage = response.getMetadata().getUsage();
        if (usage != null) {
            inputTokens += usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
            outputTokens += usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        }
        String model = response.getMetadata().getModel();
        if (model != null && !model.isBlank()) {
            servedModel = model;
        }
    }

    static Prompt withoutTemperature(Prompt prompt) {
        ChatOptions options = prompt.getOptions();
        if (options == null || options.getTemperature() == null) {
            return prompt;
        }
        return new Prompt(prompt.getInstructions(), options.mutate().temperature(null).build());
    }

    @Override
    public ChatOptions getOptions() {
        return delegate.getOptions();
    }

    long inputTokens() {
        return inputTokens;
    }

    long outputTokens() {
        return outputTokens;
    }

    String servedModel() {
        return servedModel;
    }

    boolean callFailed() {
        return callFailed;
    }

    boolean sendsTemperature() {
        return sendTemperature;
    }

    List<String> notes() {
        return notes;
    }
}
