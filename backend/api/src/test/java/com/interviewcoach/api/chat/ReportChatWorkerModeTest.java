package com.interviewcoach.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/** CHAT-01: worker 답변을 켜면 api 는 답을 QUEUED 로 넣고, worker 가 쓰는 중간 답을 메시지 조회로 보여 준다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "chat.answer.worker=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ReportChatWorkerModeTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private final String user = id();
    private final String session = id();
    private final String round = id();
    private final String report = id();

    @Autowired JdbcTemplate sql;
    @Autowired JsonMapper json;
    @LocalServerPort int port;

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY);
        properties.add("JWT_SIGNING_KEY", () -> key);
    }

    @BeforeEach
    void seed() {
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, user);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot, question_category,
                                rubric_snapshot, capture_config, stage_status, started_at, ended_at)
            VALUES (?, ?, ?, 1, 'ROOT', 'READY', '지원 동기를 말해 주세요.', 'MOTIVATION', JSON_OBJECT(), JSON_OBJECT(),
                    JSON_OBJECT(), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """, round, session, user);
        String transcript = id();
        sql.update("INSERT INTO transcript_revisions (id, round_id, status, source) VALUES (?, ?, 'OPEN', 'STT')", transcript, round);
        sql.update("UPDATE transcript_revisions SET status='FINAL', finalized_at=UTC_TIMESTAMP(6) WHERE id=?", transcript);
        sql.update("""
            INSERT INTO reports (id, round_id, transcript_revision_id, version, input_revision, status, summary,
                                 input_snapshot, model_version, prompt_version, rubric_version)
            VALUES (?, ?, ?, 1, 1, 'READY', '결론이 늦게 나왔어요.', JSON_OBJECT(), 'claude-test', 'p1', 'v1')
            """, report, round, transcript);
    }

    @AfterEach
    void clean() {
        sql.update("DELETE m FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id "
            + "WHERE c.user_id=? AND m.role='ASSISTANT'", user);
        sql.update("DELETE m FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id WHERE c.user_id=?", user);
        sql.update("DELETE FROM chat_conversations WHERE user_id=?", user);
        sql.update("DELETE FROM idempotency_keys WHERE user_id=?", user);
        sql.update("DELETE FROM consent_records WHERE user_id=?", user);
        sql.update("DELETE FROM reports WHERE round_id=?", round);
        sql.update("DELETE FROM transcript_revisions WHERE round_id=?", round);
        sql.update("DELETE FROM rounds WHERE id=?", round);
        sql.update("DELETE FROM sessions WHERE id=?", session);
        sql.update("DELETE FROM auth_token_families WHERE user_id=?", user);
        sql.update("DELETE FROM users WHERE id=?", user);
    }

    @Test
    void queuesTheAnswerForTheWorkerAndShowsItsProgress() throws Exception {
        String token = token();
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThat(post(client, "/consents", token,
                "{\"purpose\":\"CHAT_AI\",\"policy_version\":\"v2.0\",\"accepted\":true}").statusCode()).isEqualTo(201);
            var created = post(client, "/chat/conversations", token, "{\"context_report_id\":\"" + report + "\"}");
            String thread = "/chat/conversations/" + json.readTree(created.body()).path("data").path("id").asString()
                + "/messages";

            var accepted = post(client, thread, token, "{\"content\":\"결론을 먼저 말하려면?\"}");
            assertThat(accepted.statusCode()).isEqualTo(202);
            String answer = json.readTree(accepted.body()).path("data").path("assistant_message_id").asString();
            var queued = json.readTree(get(client, "/chat/messages/" + answer, token).body()).path("data");
            assertThat(queued.path("status").asString()).isEqualTo("QUEUED");
            assertThat(queued.path("content").asString()).isEmpty();

            // 답을 만드는 동안 같은 대화의 새 질문은 받지 않는다
            var second = post(client, thread, token, "{\"content\":\"하나 더 물어볼게요\"}");
            assertThat(second.statusCode()).isEqualTo(409);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE content='하나 더 물어볼게요'",
                Integer.class)).isZero();

            // worker 가 흘려 쓴 중간 답이 메시지 조회에 그대로 보인다
            sql.update("""
                UPDATE chat_messages SET status='GENERATING', content='첫 문장에', lease_token=1,
                    lease_expires_at=UTC_TIMESTAMP(6) + INTERVAL 60 SECOND WHERE id=?
                """, answer);
            var streaming = json.readTree(get(client, "/chat/messages/" + answer, token).body()).path("data");
            assertThat(streaming.path("status").asString()).isEqualTo("GENERATING");
            assertThat(streaming.path("content").asString()).isEqualTo("첫 문장에");
        }
    }

    private HttpResponse<String> get(HttpClient client, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Authorization", "Bearer " + token).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(HttpClient client, String path, String token, String content) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
            .header("Idempotency-Key", id()).POST(HttpRequest.BodyPublishers.ofString(content)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String token() {
        String family = id();
        sql.update("INSERT INTO auth_token_families (id, user_id, expires_at) VALUES (?, ?, UTC_TIMESTAMP(6) + INTERVAL 1 DAY)",
            family, user);
        var encoder = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256")).build();
        var claims = JwtClaimsSet.builder().issuer("interview-api").subject(user).claim("sid", family)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
