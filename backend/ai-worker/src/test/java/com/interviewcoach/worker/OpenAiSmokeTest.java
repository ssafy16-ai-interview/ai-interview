package com.interviewcoach.worker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "RUN_OPENAI_SMOKE", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.chat=openai",
    "spring.ai.openai.api-key=${OPENAI_API_KEY}",
    "spring.ai.openai.chat.options.model=${CHAT_MODEL}",
    "spring.ai.retry.max-attempts=1"
})
class OpenAiSmokeTest {
    @Autowired
    ChatModel model;

    @Test
    void configuredProviderReturnsText() {
        assertThat(ChatClient.create(model).prompt()
            .user("Reply with the word OK.")
            .call()
            .content()).isNotBlank();
    }
}
