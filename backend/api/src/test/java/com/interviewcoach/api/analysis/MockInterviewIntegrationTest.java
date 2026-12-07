package com.interviewcoach.api.analysis;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ActiveProfiles("mock-interview")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledIfEnvironmentVariable(named = "PIPE_TEST_RABBITMQ_VHOST", matches = "pipe01-test-.+")
class MockInterviewIntegrationTest {
    private static final byte[] KEY = new SecureRandom().generateSeed(32);
    @TempDir static Path storageDirectory;
    @LocalServerPort int port;
    @Autowired JdbcTemplate sql;
    @Autowired JsonMapper json;
    @Autowired PasswordEncoder passwords;
    private final String user = id();
    private final String outsider = id();
    private final String session = id();
    private final String round = id();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("JWT_SIGNING_KEY", () -> Base64.getUrlEncoder().withoutPadding().encodeToString(KEY));
        registry.add("spring.rabbitmq.virtual-host", () -> System.getenv("PIPE_TEST_RABBITMQ_VHOST"));
        registry.add("media.local.directory", () -> storageDirectory.toString());
    }

    @Test
    void finishesOneUploadAndReadsTheMockReportAndLocalVideo() throws Exception {
        String bearer = account(user);
        String otherToken = account(outsider);
        sql.update("INSERT INTO sessions (id,user_id,settings_snapshot,policy_version) VALUES (?,?,JSON_OBJECT(),'test')",
            session, user);
        sql.update("""
            INSERT INTO rounds (id,session_id,user_id,sequence_no,kind,status,question_snapshot,question_category,
                rubric_snapshot,capture_config,stage_status,started_at,ended_at)
            VALUES (?,?,?,1,'ROOT','FINALIZING','테스트 질문','GENERAL',JSON_OBJECT(),
                CAST('{"mode":"LOCAL_PREVIEW","video":{"mime_type":"video/webm"}}' AS JSON),
                JSON_OBJECT(),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
            """, round, session, user);
        byte[] video = "synthetic-video".getBytes(StandardCharsets.US_ASCII);
        String checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(video));
        try (var browser = HttpClient.newHttpClient()) {
            String begin = "/rounds/" + round + "/uploads";
            String initiation = """
                {"kind":"ORIGINAL_VIDEO","mime_type":"video/webm","consent_version":"video-storage-gcs-v1"}
                """;
            String media = data(send(browser, begin, bearer, "POST", initiation.getBytes(StandardCharsets.UTF_8), null))
                .path("media_id").asString();
            String upload = "/uploads/" + media;
            assertThat(send(browser, upload + "/chunks/0", bearer, "PUT", video, checksum).statusCode()).isEqualTo(200);
            byte[] manifest = """
                {"expected_chunks":1,"duration_ms":900,"manifest":[{"sequence":0,"sha256":"%s"}]}
                """.formatted(checksum).getBytes(StandardCharsets.UTF_8);
            assertThat(send(browser, upload + "/complete", bearer, "POST", manifest, null).statusCode()).isEqualTo(200);
            assertThat(send(browser, upload + "/complete", bearer, "POST", manifest, null).statusCode()).isEqualTo(200);
            String reportPath = "/rounds/" + round + "/report";
            await().atMost(Duration.ofSeconds(15)).until(() -> send(browser, reportPath, bearer, "GET", null, null).statusCode() == 200);
            var result = data(send(browser, reportPath, bearer, "GET", null, null));
            assertThat(result.path("versions").path("model").asString()).isEqualTo("mock-local");
            assertThat(result.path("summary").asString()).contains("모의 피드백");
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM analysis_jobs WHERE round_id=?", Integer.class, round)).isEqualTo(1);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM reports WHERE round_id=?", Integer.class, round)).isEqualTo(1);
            var playback = data(send(browser, "/media/" + media + "/playback", bearer, "GET", null, null));
            assertThat(playback.path("url").asString()).endsWith("/media/" + media + "/content");
            assertThat(send(browser, "/media/" + media + "/content", otherToken, "GET", null, null).statusCode()).isEqualTo(404);
            assertThat(send(browser, "/media/" + media + "/content", bearer, "GET", null, null).body()).isEqualTo(video);
            var status = data(send(browser, "/rounds/" + round + "/status", bearer, "GET", null, null));
            assertThat(status.path("original_media_id").asString()).isEqualTo(media);
            var followup = data(send(browser, "/rounds/" + round + "/followup-status", bearer, "GET", null, null));
            assertThat(followup.path("eligible").asBoolean()).isTrue();
            assertThat(send(browser, "/rounds/" + round + "/followup-status", otherToken, "GET", null, null).statusCode())
                .isEqualTo(404);
            byte[] next = json.writeValueAsBytes(json.createObjectNode().put("kind", "FOLLOWUP")
                .put("parent_round_id", round).put("expected_report_id", followup.path("source_report_id").asString()));
            String addRound = "/sessions/" + session + "/rounds";
            var child = data(send(browser, addRound, bearer, "POST", next, null));
            assertThat(child.path("kind").asString()).isEqualTo("FOLLOWUP");
            assertThat(data(send(browser, addRound, bearer, "POST", next, null)).path("id"))
                .isEqualTo(child.path("id"));
            String finish = "/sessions/" + session + "/complete";
            assertThat(send(browser, finish, bearer, "POST", null, null).statusCode()).isEqualTo(409);
            assertThat(send(browser, "/rounds/" + child.path("id").asString() + "/cancel", bearer, "POST", null, null)
                .statusCode()).isEqualTo(200);
            var previous = data(send(browser, "/rounds/" + round + "/followup-status", bearer, "GET", null, null));
            assertThat(previous.path("used").asInt()).isEqualTo(1);
            assertThat(previous.path("eligible").asBoolean()).isFalse();
            assertThat(previous.path("reason").asString()).isEqualTo("INVALID_STATE");
            assertThat(data(send(browser, finish, bearer, "POST", null, null)).path("status").asString()).isEqualTo("COMPLETED");
            String details = "/sessions/" + session;
            byte[] notes = "{\"title\":\"백엔드 연습\",\"memo\":\"검증 기준을 더 구체화하기\"}".getBytes(StandardCharsets.UTF_8);
            assertThat(send(browser, details + "/notes", otherToken, "PATCH", notes, null).statusCode()).isEqualTo(404);
            assertThat(data(send(browser, details + "/notes", bearer, "PATCH", notes, null)).path("memo").asString())
                .isEqualTo("검증 기준을 더 구체화하기");
            assertThat(data(send(browser, details, bearer, "GET", null, null)).path("title").asString())
                .isEqualTo("백엔드 연습");
            assertThat(data(send(browser, "/sessions", bearer, "GET", null, null)).path("items").get(0).path("title").asString())
                .isEqualTo("백엔드 연습");
            byte[] consent = "{\"purpose\":\"CHAT_AI\",\"policy_version\":\"v2.0\",\"accepted\":true}".getBytes(StandardCharsets.UTF_8);
            assertThat(send(browser, "/consents", bearer, "POST", consent, null).statusCode()).isEqualTo(201);
            byte[] chat = json.writeValueAsBytes(json.createObjectNode().put("context_report_id", result.path("report_id").asString()));
            String chatId = data(send(browser, "/chat/conversations", bearer, "POST", chat, null)).path("id").asString();
            String thread = "/chat/conversations/" + chatId + "/messages";
            byte[] question = "{\"content\":\"어떻게 보완할까요?\"}".getBytes(StandardCharsets.UTF_8);
            assertThat(send(browser, thread, otherToken, "GET", null, null).statusCode()).isEqualTo(404);
            var reply = data(send(browser, thread, bearer, "POST", question, null));
            String messagePath = "/chat/messages/" + reply.path("assistant_message_id").asString();
            assertThat(data(send(browser, messagePath, bearer, "GET", null, null)).path("response_mode").asString()).isEqualTo("REPORT_ONLY");
            assertThat(data(send(browser, messagePath + "/citations", bearer, "GET", null, null)).get(0)
                .path("report_id")).isEqualTo(result.path("report_id"));
            assertThat(data(send(browser, thread, bearer, "POST", question, null)).path("assistant_message_id"))
                .isEqualTo(reply.path("assistant_message_id"));
            assertThat(send(browser, details, otherToken, "DELETE", null, null).statusCode()).isEqualTo(404);
            var deletion = data(send(browser, details, bearer, "DELETE", null, null));
            String job = "/deletion-jobs/" + deletion.path("job_id").asString();
            assertThat(send(browser, details, bearer, "GET", null, null).statusCode()).isEqualTo(404);
            assertThat(send(browser, reportPath, bearer, "GET", null, null).statusCode()).isEqualTo(404);
            assertThat(send(browser, job, otherToken, "GET", null, null).statusCode()).isEqualTo(404);
            await().atMost(Duration.ofSeconds(12)).until(() -> "SUCCEEDED".equals(
                data(send(browser, job, bearer, "GET", null, null)).path("status").asString()));
            assertThat(storageDirectory.resolve("originals").resolve(media + ".webm")).doesNotExist();
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM sessions WHERE id=?", Integer.class, session)).isZero();
            sql.update("""
                INSERT INTO auth_email_credentials(user_id,email,password_hash) VALUES(?,?,?)
                """, user, user + "@example.test", passwords.encode("DeleteAccount9"));
            byte[] bad = "{\"current_password\":\"wrong\"}".getBytes(StandardCharsets.UTF_8);
            assertThat(send(browser, "/me", bearer, "DELETE", bad, null).statusCode()).isEqualTo(422);
            byte[] account = "{\"current_password\":\"DeleteAccount9\"}".getBytes(StandardCharsets.UTF_8);
            assertThat(send(browser, "/me", bearer, "DELETE", account, null).statusCode()).isEqualTo(202);
            assertThat(send(browser, "/me", bearer, "GET", null, null).statusCode()).isEqualTo(401);
            await().atMost(Duration.ofSeconds(12)).until(() ->
                sql.queryForObject("SELECT COUNT(*) FROM users WHERE id=?", Integer.class, user) == 0);
        }
    }

    @Test
    void comparesOnlySavedRootDurationsForTheSameOwnerAndQuestion() throws Exception {
        String bearer = account(user);
        account(outsider);
        String previous = id();
        String different = id();
        String foreign = id();
        try (var browser = HttpClient.newHttpClient()) {
            completedFixture(session, user, "같은 질문", 1_300, 0);
            completedFixture(different, user, "다른 질문", 1_100, 1);
            completedFixture(foreign, outsider, "같은 질문", 1_000, 1);
            String detail = "/sessions/" + session;
            assertThat(data(send(browser, detail, bearer, "GET", null, null))
                .path("answer_duration_comparison").isNull()).isTrue();
            completedFixture(previous, user, "같은 질문", 2_100, 2);
            var comparison = data(send(browser, detail, bearer, "GET", null, null)).path("answer_duration_comparison");
            assertThat(comparison.path("previous_session_id").asString()).isEqualTo(previous);
            assertThat(comparison.path("previous_duration_ms").asInt()).isEqualTo(2_100);
            assertThat(comparison.path("current_duration_ms").asInt()).isEqualTo(1_300);
            sql.update("UPDATE sessions SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?", previous);
            assertThat(data(send(browser, detail, bearer, "GET", null, null))
                .path("answer_duration_comparison").isNull()).isTrue();
        } finally {
            sql.update("DELETE FROM rounds WHERE session_id IN (?,?,?,?)", session, previous, different, foreign);
            sql.update("DELETE FROM sessions WHERE id IN (?,?,?,?)", session, previous, different, foreign);
        }
    }

    private void completedFixture(String id, String owner, String question, int duration, int hoursAgo) {
        sql.update("""
            INSERT INTO sessions(id,user_id,status,created_at,ended_at,settings_snapshot,policy_version)
            VALUES (?,?,'COMPLETED',UTC_TIMESTAMP(6)-INTERVAL ? HOUR,UTC_TIMESTAMP(6)-INTERVAL ? HOUR,JSON_OBJECT(),'test')
            """, id, owner, hoursAgo, hoursAgo);
        sql.update("""
            INSERT INTO rounds(id,session_id,user_id,sequence_no,kind,status,question_snapshot,question_category,
                rubric_snapshot,capture_config,stage_status,started_at,ended_at,duration_ms)
            VALUES (?,?,?,1,'ROOT','PARTIAL_READY',?,'GENERAL',JSON_OBJECT(),JSON_OBJECT(),JSON_OBJECT(),
                UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),?)
            """, id(), id, owner, question, duration);
    }

    @AfterEach
    void removeFixtures() {
        sql.update("""
            DELETE t FROM deletion_tombstones t JOIN deletion_jobs j ON j.id=t.deletion_job_id
            WHERE j.target_id IN (?,?)
            """, session, user);
        sql.update("DELETE FROM deletion_jobs WHERE target_id IN (?,?)", session, user);
        sql.update("DELETE FROM idempotency_keys WHERE user_id=?", user);
        sql.queryForList("SELECT id FROM rounds WHERE session_id=? AND id<>? ORDER BY sequence_no DESC", String.class, session, round)
            .forEach(id -> sql.update("DELETE FROM rounds WHERE id=?", id));
        sql.update("DELETE FROM processed_events WHERE round_id=?", round);
        sql.update("DELETE FROM outbox_events WHERE aggregate_id=?", round);
        sql.update("""
            DELETE fs FROM followup_sources fs JOIN followup_candidates c ON c.id=fs.candidate_id
                JOIN reports p ON p.id=c.report_id WHERE p.round_id=?
            """, round);
        sql.update("DELETE c FROM followup_candidates c JOIN reports p ON p.id=c.report_id WHERE p.round_id=?", round);
        sql.update("DELETE f FROM feedback_items f JOIN reports p ON p.id=f.report_id WHERE p.round_id=?", round);
        sql.update("DELETE FROM analysis_jobs WHERE round_id=?", round);
        sql.update("DELETE FROM reports WHERE round_id=?", round);
        sql.update("DELETE s FROM transcript_spans s JOIN transcript_revisions t ON t.id=s.transcript_revision_id WHERE t.round_id=?", round);
        sql.update("DELETE FROM transcript_revisions WHERE round_id=?", round);
        sql.update("DELETE c FROM upload_chunks c JOIN media_assets a ON c.media_id=a.id WHERE a.round_id=?", round);
        sql.update("DELETE FROM media_assets WHERE round_id=?", round);
        sql.update("DELETE FROM rounds WHERE id=?", round);
        sql.update("DELETE FROM sessions WHERE id=?", session);
        sql.update("DELETE FROM consent_records WHERE user_id=?", user);
        sql.update("DELETE FROM auth_token_families WHERE user_id IN (?,?)", user, outsider);
        sql.update("DELETE FROM auth_email_credentials WHERE user_id IN (?,?)", user, outsider);
        sql.update("DELETE FROM users WHERE id IN (?,?)", user, outsider);
    }

    private String account(String userId) {
        String family = id();
        sql.update("INSERT INTO users (id,provider,provider_subject) VALUES (?,'GOOGLE',?)", userId, userId);
        sql.update("INSERT INTO auth_token_families (id,user_id,expires_at) VALUES (?,?,UTC_TIMESTAMP(6)+INTERVAL 1 DAY)", family, userId);
        var encoder = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(KEY, "HmacSHA256")).build();
        var claims = JwtClaimsSet.builder().issuer("interview-api").subject(userId).claim("sid", family)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private HttpResponse<byte[]> send(HttpClient browser, String path, String token, String method, byte[] bytes, String hash)
        throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + token);
        if (bytes != null) builder.header("Content-Type", hash == null ? "application/json" : "application/octet-stream");
        if (hash != null) builder.header("X-Content-SHA256", hash);
        if (path.endsWith("/rounds") && "POST".equals(method)) builder.header("Idempotency-Key", "mock-followup-test");
        if (path.startsWith("/chat/") && "POST".equals(method)) builder.header("Idempotency-Key", "mock-chat-test");
        if ("DELETE".equals(method)) builder.header("Idempotency-Key", "mock-deletion-test");
        return browser.send(builder.method(method, bytes == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode data(HttpResponse<byte[]> response) {
        assertThat(response.statusCode()).isBetween(200, 299);
        return json.readTree(response.body()).path("data");
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
