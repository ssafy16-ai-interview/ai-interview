package com.interviewcoach.api;

import java.net.URI;
import java.net.CookieManager;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "AUTH_COOKIE_SECURE=false")
class ApiApplicationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TEST_KEY = Base64.getUrlEncoder().withoutPadding().encodeToString(new SecureRandom().generateSeed(32));
    private final String email = "auth-" + UUID.randomUUID() + "@example.test";
    private final String otherEmail = "auth-" + UUID.randomUUID() + "@example.test";
    private final String passphrase = "Sample" + UUID.randomUUID() + "7";
    private final String bankId = UUID.randomUUID().toString();
    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        properties.add("JWT_SIGNING_KEY", () -> TEST_KEY);
    }

    @AfterEach
    void removeSyntheticAccount() {
        jdbc.queryForList("SELECT user_id FROM auth_email_credentials WHERE email IN (?, ?)", String.class, email, otherEmail).forEach(id -> {
            jdbc.update("DELETE sb FROM session_baselines sb JOIN sessions s ON s.id = sb.session_id WHERE s.user_id = ?", id);
            jdbc.update("DELETE FROM idempotency_keys WHERE user_id = ?", id);
            jdbc.update("DELETE FROM rounds WHERE user_id = ?", id);
            jdbc.update("DELETE FROM sessions WHERE user_id = ?", id);
            jdbc.update("UPDATE auth_refresh_tokens SET consumed_at = NULL, replaced_by_id = NULL WHERE family_id IN (SELECT id FROM auth_token_families WHERE user_id = ?)", id);
            jdbc.update("DELETE FROM auth_refresh_tokens WHERE family_id IN (SELECT id FROM auth_token_families WHERE user_id = ?)", id);
            jdbc.update("DELETE FROM auth_token_families WHERE user_id = ?", id);
            jdbc.update("DELETE FROM consent_records WHERE user_id = ?", id);
            jdbc.update("DELETE FROM auth_email_credentials WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        });
        jdbc.update("DELETE FROM questions WHERE id = ?", bankId);
    }

    @Test
    void healthAndFlywayMigrationsAreAvailable() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
            URI.create("http://127.0.0.1:" + port + "/actuator/health")).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("\"status\":\"UP\"");
        }

        assertThat(jdbc.queryForList(
            "SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank",
            String.class)).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
    }

    @Test
    void emailSignupLoginRefreshReplayAndLogout() throws Exception {
        CookieManager cookies = new CookieManager();
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build()) {
            String csrf = data(get(client, "/auth/csrf", null)).get("token").asText();
            String signup = signupBody(email.toUpperCase(java.util.Locale.ROOT));
            var created = post(client, "/auth/signup", signup, csrf, origin());
            assertThat(created.statusCode()).isEqualTo(201);
            String userId = data(created).get("id").asText();
            assertThat(data(created).get("email").asText()).isEqualTo(email);
            assertThat(jdbc.queryForObject("SELECT password_hash FROM auth_email_credentials WHERE email = ?", String.class, email))
                .isNotEqualTo(passphrase);
            long usersBeforeDuplicate = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE provider = 'EMAIL'", Long.class);
            assertThat(post(client, "/auth/signup", signupBody(email), csrf, origin()).statusCode()).isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE provider = 'EMAIL'", Long.class)).isEqualTo(usersBeforeDuplicate);

            assertThat(post(client, "/auth/login", loginBody(email, "invalid"), csrf, origin()).statusCode()).isEqualTo(401);
            assertThat(get(client, "/me", null).statusCode()).isEqualTo(401);
            var loggedIn = post(client, "/auth/login", loginBody(email, passphrase), csrf, origin());
            assertThat(loggedIn.statusCode()).isEqualTo(200);
            assertThat(loggedIn.headers().allValues("set-cookie")).anySatisfy(value ->
                assertThat(value).contains("interview_refresh=", "HttpOnly", "SameSite=Lax", "Path=/api/v1/auth"));
            String access = data(loggedIn).get("access_token").asText();
            assertThat(data(get(client, "/me", access)).get("id").asText()).isEqualTo(userId);
            String oldRefresh = refreshValue(cookies);
            var renewed = post(client, "/auth/refresh", null, csrf, origin());
            assertThat(renewed.statusCode()).isEqualTo(200);
            assertThat(refreshValue(cookies)).isNotEqualTo(oldRefresh);
            String renewedAccess = data(renewed).get("access_token").asText();
            cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("interview_refresh"))
                .findFirst().orElseThrow().setValue(oldRefresh);
            var replay = post(client, "/auth/refresh", null, csrf, origin());
            assertThat(replay.statusCode()).isEqualTo(401);
            assertThat(JSON.readTree(replay.body()).at("/error/code").asText()).isEqualTo("REFRESH_REUSED");
            assertThat(get(client, "/me", renewedAccess).statusCode()).isEqualTo(401);

            var secondLogin = post(client, "/auth/login", loginBody(email, passphrase), csrf, origin());
            String secondAccess = data(secondLogin).get("access_token").asText();
            assertThat(post(client, "/auth/logout", null, csrf, origin()).statusCode()).isEqualTo(204);
            assertThat(post(client, "/auth/logout", null, csrf, origin()).statusCode()).isEqualTo(204);
            assertThat(get(client, "/me", secondAccess).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void rejectsMissingCsrfAndWrongOriginBeforeSignup() throws Exception {
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            String csrf = data(get(client, "/auth/csrf", null)).get("token").asText();
            var missingCsrf = post(client, "/auth/signup", signupBody(email), null, origin());
            assertThat(missingCsrf.statusCode()).isEqualTo(403);
            assertThat(JSON.readTree(missingCsrf.body()).at("/error/code").asText()).isEqualTo("CSRF_INVALID");
            var wrongOrigin = post(client, "/auth/signup", signupBody(email), csrf, "https://unrelated.example.test");
            assertThat(wrongOrigin.statusCode()).isEqualTo(403);
            assertThat(JSON.readTree(wrongOrigin.body()).at("/error/code").asText()).isEqualTo("ORIGIN_DENIED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_email_credentials WHERE email = ?", Integer.class, email)).isZero();
        }
    }

    @Test
    void createsOneOwnedSessionAndRootWhenRequestsRepeatConcurrently() throws Exception {
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var identity = loginAccount(client, email);
            var other = loginAccount(client, otherEmail);
            String input = customQuestion("프로젝트에서 해결한 문제를 설명해 주세요.", 45);
            assertThat(client.send(workRequest("/sessions", null, "anonymous", input), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(401);
            var invalid = client.send(workRequest("/sessions", identity.token(), "invalid", customQuestion("질문", 29)), HttpResponse.BodyHandlers.ofString());
            assertThat(invalid.statusCode()).isEqualTo(422);
            var forged = client.send(workRequest("/sessions", identity.token(), "forged", input.replaceFirst("\\{", "{\"user_id\":\"" + other.id() + "\",")), HttpResponse.BodyHandlers.ofString());
            assertThat(forged.statusCode()).isEqualTo(422);
            var request = workRequest("/sessions", identity.token(), "start-once", input);
            var a = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            var b = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
            var first = a.join();
            var second = b.join();
            assertThat(first.statusCode()).isEqualTo(201);
            assertThat(second.statusCode()).isEqualTo(201);
            assertThat(data(first)).isEqualTo(data(second));
            String session = data(first).at("/session/id").asText();
            String round = data(first).at("/root_round/id").asText();
            assertThat(first.headers().firstValue("Location")).contains("/api/v1/sessions/" + session);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sessions WHERE user_id = ?", Integer.class, identity.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rounds WHERE session_id = ? AND user_id = ? AND kind = 'ROOT' AND status = 'CREATED'", Integer.class, session, identity.id())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT question_snapshot FROM rounds WHERE id = ?", String.class, round)).isEqualTo("프로젝트에서 해결한 문제를 설명해 주세요.");
            assertThat(data(get(client, "/sessions/" + session, identity.token())).get("answer_limit_sec").intValue()).isEqualTo(45);
            assertThat(get(client, "/sessions/" + session, other.token()).statusCode()).isEqualTo(404);
            assertThat(client.send(workRequest("/rounds/" + round + "/cancel", other.token(), null, null), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);

            var conflict = client.send(workRequest("/sessions", identity.token(), "different-key", input), HttpResponse.BodyHandlers.ofString());
            assertThat(conflict.statusCode()).isEqualTo(409);
            assertThat(JSON.readTree(conflict.body()).at("/error/details/session_id").asText()).isEqualTo(session);
            var keyConflict = client.send(workRequest("/sessions", identity.token(), "start-once", customQuestion("다른 질문", 45)), HttpResponse.BodyHandlers.ofString());
            assertThat(keyConflict.statusCode()).isEqualTo(409);
            assertThat(JSON.readTree(keyConflict.body()).at("/error/code").asText()).isEqualTo("IDEMPOTENCY_CONFLICT");
            assertThat(client.send(workRequest("/rounds/" + round + "/cancel", identity.token(), null, null), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            assertThat(data(get(client, "/sessions/" + session, identity.token())).get("status").asText()).isEqualTo("CANCELLED");
            assertThat(client.send(workRequest("/sessions", identity.token(), "fresh-key", input), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(201);
        }
    }

    @Test
    void bankQuestionStoresTheOriginalSnapshotAndChoosesAnOwnedPreviousSession() throws Exception {
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var identity = loginAccount(client, email);
            var prior = client.send(workRequest("/sessions", identity.token(), "prior", customQuestion("이전 질문", 30)), HttpResponse.BodyHandlers.ofString());
            assertThat(prior.statusCode()).isEqualTo(201);
            String priorSession = data(prior).at("/session/id").asText();
            jdbc.update("UPDATE rounds SET status='READY', started_at=created_at, ended_at=UTC_TIMESTAMP(6) WHERE session_id=?", priorSession);
            jdbc.update("UPDATE sessions SET status='COMPLETED', ended_at=UTC_TIMESTAMP(6) WHERE id=?", priorSession);
            jdbc.update("INSERT INTO questions (id, text, category, rubric, version) VALUES (?, ?, 'GENERAL', JSON_OBJECT(), 1)", bankId, "면접 때 표시한 질문");
            String bank = JSON.writeValueAsString(java.util.Map.of("question", java.util.Map.of("source", "BANK", "question_id", bankId), "answer_limit_sec", 300));
            var response = client.send(workRequest("/sessions", identity.token(), "bank", bank), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(201);
            var data = data(response);
            assertThat(data.at("/session/comparison_baseline_session_id").asText()).isEqualTo(priorSession);
            String session = data.at("/session/id").asText();
            jdbc.update("UPDATE questions SET text=?, version=2 WHERE id=?", "바뀐 질문", bankId);
            assertThat(data(get(client, "/sessions/" + session, identity.token())).at("/rounds/0/question_text").asText()).isEqualTo("면접 때 표시한 질문");
        }
    }

    @Test
    void keepsThePreparedQuestionTypeAndPostingEvidenceForTheRecord() throws Exception {
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var identity = loginAccount(client, email);
            String body = JSON.writeValueAsString(java.util.Map.of(
                "question", java.util.Map.of("source", "CUSTOM", "text", "배포 경험을 말해 주세요.", "category", "GENERAL"),
                "answer_limit_sec", 60,
                "prepared_question", java.util.Map.of("type", "job", "requirement", "배포 경험", "evidence", "서비스를 배포해 본 분")));
            var response = client.send(workRequest("/sessions", identity.token(), "prepared", body), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(201);
            String session = data(response).at("/session/id").asText();
            var detail = data(get(client, "/sessions/" + session, identity.token()));
            assertThat(detail.at("/prepared_question/type").asText()).isEqualTo("job");
            assertThat(detail.at("/prepared_question/requirement").asText()).isEqualTo("배포 경험");
            assertThat(detail.at("/prepared_question/evidence").asText()).isEqualTo("서비스를 배포해 본 분");
            String round = data(response).at("/root_round/id").asText();
            assertThat(client.send(workRequest("/rounds/" + round + "/cancel", identity.token(), null, null), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            var plain = client.send(workRequest("/sessions", identity.token(), "plain", customQuestion("질문", 30)), HttpResponse.BodyHandlers.ofString());
            assertThat(plain.statusCode()).isEqualTo(201);
            var none = data(plain).at("/session/prepared_question");
            assertThat(none.isNull() || none.isMissingNode()).isTrue();
        }
    }

    @Test
    void savesOwnedCaptureStateAndTimesOnceAcrossRetries() throws Exception {
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var owner = loginAccount(client, email);
            var other = loginAccount(client, otherEmail);
            var created = sendWork(client, "/sessions", owner.token(), "capture-root", customQuestion("촬영 시각 검증", 30));
            assertThat(created.statusCode()).isEqualTo(201);
            String root = data(created).at("/root_round/id").stringValue();
            String round = "/rounds/" + root;
            String video = """
                {"video":{"mime_type":"video/webm"}}
                """;
            assertThat(sendWork(client, round + "/start", null, null, video).statusCode()).isEqualTo(401);
            assertThat(sendWork(client, round + "/start", other.token(), null, video).statusCode()).isEqualTo(404);
            assertThat(sendWork(client, round + "/end-capture", other.token(), null, null).statusCode()).isEqualTo(404);
            assertThat(sendWork(client, round + "/end-capture", owner.token(), null, null).statusCode()).isEqualTo(409);
            var unsupported = sendWork(client, round + "/start", owner.token(), null, video.replace("webm", "unknown"));
            assertThat(unsupported.statusCode()).isEqualTo(422);
            assertThat(jdbc.queryForObject("SELECT started_at FROM rounds WHERE id=?", LocalDateTime.class, root)).isNull();

            var start = sendWork(client, round + "/start", owner.token(), null, video);
            assertThat(start.statusCode()).isEqualTo(200);
            assertThat(data(start).get("status").stringValue()).isEqualTo("RECORDING");
            assertThat(data(start).get("input_revision").intValue()).isEqualTo(1);
            assertThat(data(sendWork(client, round + "/start", owner.token(), null, video))).isEqualTo(data(start));
            assertThat(sendWork(client, round + "/start", owner.token(), null, video.replace("webm", "mp4")).statusCode()).isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT status FROM rounds WHERE id=?", String.class, root)).isEqualTo("RECORDING");
            assertThat(jdbc.queryForObject("SELECT ended_at FROM rounds WHERE id=?", LocalDateTime.class, root)).isNull();

            var end = sendWork(client, round + "/end-capture", owner.token(), null, null);
            assertThat(end.statusCode()).isEqualTo(200);
            assertThat(data(end).get("status").stringValue()).isEqualTo("FINALIZING");
            var savedStart = Instant.parse(data(start).get("started_at").stringValue());
            var savedEnd = Instant.parse(data(end).get("ended_at").stringValue());
            assertThat(savedEnd).isAfterOrEqualTo(savedStart);
            assertThat(data(sendWork(client, round + "/end-capture", owner.token(), null, null))).isEqualTo(data(end));
            assertThat(sendWork(client, round + "/start", owner.token(), null, video).statusCode()).isEqualTo(409);
            assertThat(jdbc.queryForObject("SELECT status FROM rounds WHERE id=?", String.class, root)).isEqualTo("FINALIZING");
            assertThat(jdbc.queryForObject("SELECT started_at FROM rounds WHERE id=?", LocalDateTime.class, root))
                .isEqualTo(LocalDateTime.ofInstant(savedStart, ZoneOffset.UTC));
            assertThat(jdbc.queryForObject("SELECT ended_at FROM rounds WHERE id=?", LocalDateTime.class, root))
                .isEqualTo(LocalDateTime.ofInstant(savedEnd, ZoneOffset.UTC));
            assertThat(jdbc.queryForObject("SELECT duration_ms FROM rounds WHERE id=?", Integer.class, root)).isNull();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM analysis_jobs WHERE round_id=?", Integer.class, root)).isZero();

            assertThat(sendWork(client, round + "/cancel", owner.token(), null, null).statusCode()).isEqualTo(200);
            assertThat(jdbc.queryForObject("SELECT ended_at FROM rounds WHERE id=?", LocalDateTime.class, root))
                .isEqualTo(LocalDateTime.ofInstant(savedEnd, ZoneOffset.UTC));
            assertThat(sendWork(client, "/sessions", owner.token(), "next-root", customQuestion("다음 촬영", 30)).statusCode()).isEqualTo(201);
        }
    }

    private record Identity(String id, String token) {}

    @Test
    void editsAccountAndRecordsConsentWithdrawal() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var owner = loginAccount(client, email);
            var patch = HttpRequest.newBuilder(URI.create(origin() + "/api/v1/me"))
                .header("Authorization", "Bearer " + owner.token()).header("Content-Type", "application/json");
            var wrong = patch.copy().method("PATCH", HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                java.util.Map.of("display_name", "새 이름", "current_password", "bad", "new_password", "TestReplacement9")))).build();
            assertThat(client.send(wrong, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(422);
            var change = patch.method("PATCH", HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                java.util.Map.of("display_name", "새 이름", "current_password", passphrase, "new_password", "TestReplacement9")))).build();
            assertThat(data(client.send(change, HttpResponse.BodyHandlers.ofString())).path("display_name").asString()).isEqualTo("새 이름");

            var accepted = sendWork(client, "/consents", owner.token(), null,
                "{\"purpose\":\"CHAT_AI\",\"policy_version\":\"v2.0\",\"accepted\":true}");
            assertThat(accepted.statusCode()).isEqualTo(201);
            var withdrawn = sendWork(client, "/consents", owner.token(), null,
                "{\"purpose\":\"CHAT_AI\",\"policy_version\":\"v2.0\",\"accepted\":false}");
            assertThat(withdrawn.statusCode()).isEqualTo(201);
            assertThat(data(get(client, "/consents/current", owner.token())).path("items").get(3).path("accepted").asBoolean()).isFalse();

            String csrf = data(get(client, "/auth/csrf", null)).path("token").asString();
            assertThat(post(client, "/auth/login", loginBody(email, passphrase), csrf, origin()).statusCode()).isEqualTo(401);
            assertThat(post(client, "/auth/login", loginBody(email, "TestReplacement9"), csrf, origin()).statusCode()).isEqualTo(200);
        }
    }

    private Identity loginAccount(HttpClient client, String accountEmail) throws Exception {
        String csrf = data(get(client, "/auth/csrf", null)).get("token").asText();
        var signup = post(client, "/auth/signup", signupBody(accountEmail), csrf, origin());
        assertThat(signup.statusCode()).isEqualTo(201);
        // Separate cookie jars prevent signing in as the second account from revoking the first family.
        try (HttpClient loginClient = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            String loginCsrf = data(get(loginClient, "/auth/csrf", null)).get("token").asText();
            var login = post(loginClient, "/auth/login", loginBody(accountEmail, passphrase), loginCsrf, origin());
            assertThat(login.statusCode()).isEqualTo(200);
            return new Identity(data(signup).get("id").asText(), data(login).get("access_token").asText());
        }
    }

    private HttpRequest workRequest(String path, String token, String key, String body) {
        var builder = HttpRequest.newBuilder(URI.create(origin() + "/api/v1" + path));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (key != null) builder.header("Idempotency-Key", key);
        if (body != null) builder.header("Content-Type", "application/json");
        return builder.POST(body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private HttpResponse<String> sendWork(HttpClient client, String path, String token, String key, String body) throws Exception {
        return client.send(workRequest(path, token, key, body), HttpResponse.BodyHandlers.ofString());
    }

    private static String customQuestion(String text, int seconds) {
        return JSON.writeValueAsString(java.util.Map.of("question", java.util.Map.of("source", "CUSTOM", "text", text, "category", "GENERAL"),
            "job_role", "백엔드", "answer_limit_sec", seconds));
    }

    private String origin() { return "http://127.0.0.1:" + port; }

    private String signupBody(String accountEmail) {
        return JSON.writeValueAsString(java.util.Map.of("display_name", "Synthetic Tester", "email", accountEmail,
            "password", passphrase, "terms_accepted", true, "privacy_accepted", true));
    }

    private static String loginBody(String accountEmail, String passphrase) {
        return JSON.writeValueAsString(java.util.Map.of("email", accountEmail, "password", passphrase));
    }

    private HttpResponse<String> get(HttpClient client, String path, String bearer) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(origin() + "/api/v1" + path));
        if (bearer != null) builder.header("Authorization", "Bearer " + bearer);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(HttpClient client, String path, String json, String csrf, String origin) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(origin() + "/api/v1" + path)).header("Origin", origin);
        if (csrf != null) builder.header("X-CSRF-Token", csrf);
        if (json != null) builder.header("Content-Type", "application/json");
        return client.send(builder.POST(json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json)).build(),
            HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode data(HttpResponse<String> response) { return JSON.readTree(response.body()).get("data"); }

    private static String refreshValue(CookieManager cookies) {
        return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("interview_refresh"))
            .findFirst().orElseThrow().getValue();
    }
}
