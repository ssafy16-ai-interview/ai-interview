package com.interviewcoach.api.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.interviewcoach.api.ApiResponses;
import com.interviewcoach.api.auth.ConsentVersions;
import com.interviewcoach.api.media.AnalysisVideoSource;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 입장권의 external_stt: 계정의 외부 전사 처리 동의가 지금 버전일 때만 싣는다(AI-01 12차). */
class VisionTicketsTest {
    private static final String ROUND = "0b6f8f2e-3c1d-4f5a-9b7e-2d4c6a8e0f12";
    private static final String USER = "user-1";
    private final JsonMapper json = JsonMapper.builder().build();
    private final VisionMapper store = mock(VisionMapper.class);
    private final VisionTickets tickets = new VisionTickets(store, json, mock(AnalysisVideoSource.class), "secret");
    private final Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(USER).build();

    private JsonNode claims(Boolean consent) {
        when(store.ownedRound(ROUND, USER)).thenReturn(new VisionMapper.RoundState(2, "RECORDING"));
        when(store.externalSttAccepted(USER, ConsentVersions.EXTERNAL_STT)).thenReturn(consent);
        var response = tickets.issue(jwt, ROUND, null, null, null);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var ticket = ((ApiResponses.Success<?>) response.getBody()).data();
        String body = ((VisionTickets.Ticket) ticket).ticket().split("\\.")[0];
        return json.readTree(Base64.getUrlDecoder().decode(body));
    }

    @Test
    void consentedAccountGetsExternalSttClaim() {
        var claims = claims(true);
        assertThat(claims.path("external_stt").asBoolean()).isTrue();
        assertThat(claims.path("input_revision").asInt()).isEqualTo(2);
        verify(store).externalSttAccepted(USER, ConsentVersions.EXTERNAL_STT);
    }

    @Test
    void withdrawnOrMissingOrOldConsentOmitsTheClaim() {
        // 철회(false), 기록 없음(null), 예전 버전 동의(쿼리가 false) 모두 vision 은 음성을 보내지 않는다
        assertThat(claims(false).has("external_stt")).isFalse();
        assertThat(claims(null).has("external_stt")).isFalse();
    }

    @Test
    void externalSttHasItsOwnPolicyVersion() {
        // 예전 「외부 전사 처리」(v2.0) 동의는 무엇을 보내는지 설명 없이 받은 것이라 다시 묻는다
        assertThat(ConsentVersions.of("EXTERNAL_STT")).isEqualTo(ConsentVersions.EXTERNAL_STT).isNotEqualTo("v2.0");
        assertThat(ConsentVersions.EXTERNAL_STT.length()).isLessThanOrEqualTo(40); // consent_records.policy_version
    }
}
