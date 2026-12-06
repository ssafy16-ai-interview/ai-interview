package com.interviewcoach.api;

import java.net.URI;
import java.net.CookieManager;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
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
    private final String passphrase = "Sample" + UUID.randomUUID() + "7";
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
        jdbc.queryForList("SELECT user_id FROM auth_email_credentials WHERE email = ?", String.class, email).forEach(id -> {
            jdbc.update("UPDATE auth_refresh_tokens SET consumed_at = NULL, replaced_by_id = NULL WHERE family_id IN (SELECT id FROM auth_token_families WHERE user_id = ?)", id);
            jdbc.update("DELETE FROM auth_refresh_tokens WHERE family_id IN (SELECT id FROM auth_token_families WHERE user_id = ?)", id);
            jdbc.update("DELETE FROM auth_token_families WHERE user_id = ?", id);
            jdbc.update("DELETE FROM auth_email_credentials WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        });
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
            String.class)).containsExactly("1", "2", "3", "4", "5", "6");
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
