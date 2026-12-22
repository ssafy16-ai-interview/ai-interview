package com.interviewcoach.api.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SessionInputTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode body(String prepared) {
        return JSON.readTree("""
            {"question":{"source":"CUSTOM","text":"배포 경험을 말해 주세요.","category":"GENERAL"},"answer_limit_sec":60%s}
            """.formatted(prepared == null ? "" : ",\"prepared_question\":" + prepared));
    }

    @Test
    void preparedQuestionIsOptional() {
        assertThat(SessionService.parse(body(null)).prepared()).isNull();
        assertThat(SessionService.parse(body("null")).prepared()).isNull();
    }

    @Test
    void keepsAnAllowedTypeWithItsRequirementAndEvidence() {
        var prepared = SessionService.parse(body("{\"type\":\"job\",\"requirement\":\" 배포 경험 \",\"evidence\":\"서비스를 배포해 본 분\"}")).prepared();
        assertThat(prepared).isEqualTo(new SessionService.PreparedQuestion("job", "배포 경험", "서비스를 배포해 본 분"));
        assertThat(SessionService.parse(body("{\"type\":\"pressure\"}")).prepared())
            .isEqualTo(new SessionService.PreparedQuestion("pressure", null, null));
    }

    @Test
    void rejectsUnknownTypesLongTextExtraFieldsAndBankQuestions() {
        String longText = "가".repeat(351);
        for (String bad : new String[] {
            "{\"type\":\"TECHNICAL\"}", "{\"requirement\":\"요건\"}", "{\"type\":\"job\",\"evidence\":\"" + longText + "\"}",
            "{\"type\":\"job\",\"requirement\":\"" + longText + "\"}", "{\"type\":\"job\",\"question\":\"x\"}", "\"job\"",
        }) {
            assertThatThrownBy(() -> SessionService.parse(body(bad))).as(bad).isInstanceOf(RuntimeException.class);
        }
        assertThat(SessionService.parse(body("{\"type\":\"job\",\"evidence\":\"" + "가".repeat(350) + "\"}")).prepared().evidence()).hasSize(350);
        JsonNode bank = JSON.readTree("""
            {"question":{"source":"BANK","question_id":"0b8f2c3e-1d2a-4b5c-8d9e-0f1a2b3c4d5e"},"answer_limit_sec":60,"prepared_question":{"type":"job"}}
            """);
        assertThatThrownBy(() -> SessionService.parse(bank)).isInstanceOf(RuntimeException.class);
    }
}
