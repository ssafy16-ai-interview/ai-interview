package com.interviewcoach.api.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
    classes = {com.interviewcoach.api.ApiApplication.class, SocialLoginIntegrationTest.FakeRegistrations.class},
    properties = "AUTH_COOKIE_SECURE=false")
class SocialLoginIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGIN = "http://127.0.0.1:" + randomPort();
    private static final HttpServer PROVIDER = startProvider();
    private static final String PROVIDER_ORIGIN = "http://127.0.0.1:" + PROVIDER.getAddress().getPort();
    private static final RSAKey SIGNER = key();
    private static final Map<String, Map<String, String>> CODES = new ConcurrentHashMap<>();

    @Autowired
    JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("server.port", () -> URI.create(ORIGIN).getPort());
        properties.add("JWT_SIGNING_KEY", EmailAuthService::randomToken);
    }

    @AfterAll
    static void stopProvider() {
        PROVIDER.stop(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"google", "naver", "kakao"})
    void loginReusesProviderIdentityAndIssuesServiceTokens(String provider) throws Exception {
        try (var browser = browser()) {
            var providers = get(browser, "/api/v1/auth/providers");
            assertThat(providers.body()).contains("google", "naver", "kakao");
            var first = login(browser, provider, "same-subject");
            var second = login(browser, provider, "same-subject");
            assertThat(first).isEqualTo(second);
        }
    }

    @Test
    void rejectsWrongStateProviderAndReplayWithoutCreatingAServiceSession() throws Exception {
        try (var browser = browser()) {
            var start = begin(browser, "google");
            String state = start.get("state");
            assertThat(location(get(browser, SocialProviders.callbackPath("kakao") + "?code=fake&state=" + state)))
                .endsWith("/auth/complete?error=failed");
            assertThat(location(get(browser, SocialProviders.callbackPath("google") + "?code=fake&state=invalid")))
                .endsWith("/auth/complete?error=failed");
            var callback = SocialProviders.callbackPath("google") + "?error=access_denied&state=" + state;
            assertThat(location(get(browser, callback))).endsWith("/auth/complete?error=cancelled");
            assertThat(location(get(browser, callback))).endsWith("/auth/complete?error=failed");
            assertThat(get(browser, "/api/v1/me").statusCode()).isEqualTo(401);
        }
    }

    @Test
    void rejectsExternalReturnPathsAndSeparatesIdenticalProviderSubjects() throws Exception {
        try (var browser = browser()) {
            String google = login(browser, "google", "same-subject", "//outside.example", "/auth/complete");
            assertThat(google).isNotEqualTo(login(browser, "naver", "same-subject"));
        }
    }

    @Test
    void naverRejectsMismatchedUserInfoAndDoesNotLabelProviderRejectionAsCancellation() throws Exception {
        try (var browser = browser()) {
            var start = begin(browser, "naver");
            assertThat(location(get(browser, SocialProviders.callbackPath("naver")
                + "?error=access_denied&state=" + start.get("state")))).endsWith("/auth/complete?error=failed");
            var authorization = begin(browser, "naver");
            String code = UUID.randomUUID().toString();
            authorization.put("subject", "different-from-user-info");
            CODES.put(code, authorization);
            var callback = get(browser, SocialProviders.callbackPath("naver") + "?code=" + code
                + "&state=" + authorization.get("state"));
            assertThat(location(callback)).endsWith("/auth/complete?error=failed");
            assertThat(get(browser, "/api/v1/me").statusCode()).isEqualTo(401);
        }
    }

    @Test
    void kakaoReauthenticationFillsOnlyTheDefaultDisplayName() throws Exception {
        try (var browser = browser()) {
            String subject = "kakao-" + UUID.randomUUID();
            String user = login(browser, "kakao", subject);
            assertThat(displayName(user)).isEqualTo("면접 연습 사용자");
            assertThat(login(browser, "kakao", subject, "/account", "/auth/complete?next=/account", "카카오 별명"))
                .isEqualTo(user);
            assertThat(displayName(user)).isEqualTo("카카오 별명");
            jdbc.update("UPDATE users SET display_name=? WHERE id=?", "직접 정한 이름", user);
            assertThat(login(browser, "kakao", subject, "/account", "/auth/complete?next=/account", "다른 별명"))
                .isEqualTo(user);
            assertThat(displayName(user)).isEqualTo("직접 정한 이름");
        }
    }

    private String displayName(String id) {
        return jdbc.queryForObject("SELECT display_name FROM users WHERE id=?", String.class, id);
    }

    @Test
    void deletingSocialAccountRequiresRecentProviderLogin() throws Exception {
        try (var browser = browser()) {
            String subject = "delete-" + UUID.randomUUID();
            String user = login(browser, "google", subject);
            String token = refresh(browser);
            jdbc.update("UPDATE auth_token_families SET created_at=UTC_TIMESTAMP(6)-INTERVAL 6 MINUTE WHERE user_id=?", user);
            var stale = deleteAccount(browser, token);
            assertThat(stale.statusCode()).isEqualTo(422);
            assertThat(stale.body()).contains("RECENT_LOGIN_REQUIRED");
            assertThat(login(browser, "google", subject)).isEqualTo(user);
            assertThat(deleteAccount(browser, refresh(browser)).statusCode()).isEqualTo(202);
        }
    }

    private static HttpResponse<String> deleteAccount(HttpClient browser, String token) throws Exception {
        return browser.send(HttpRequest.newBuilder(URI.create(ORIGIN + "/api/v1/me"))
            .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .method("DELETE", HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String login(HttpClient browser, String provider, String subject) throws Exception {
        return login(browser, provider, subject, "/history", "/auth/complete?next=/history");
    }

    private static String login(HttpClient browser, String provider, String subject, String next, String completion)
            throws Exception {
        return login(browser, provider, subject, next, completion, null);
    }

    private static String login(HttpClient browser, String provider, String subject, String next, String completion,
            String nickname) throws Exception {
        var authorization = begin(browser, provider, next);
        String code = UUID.randomUUID().toString();
        authorization.put("subject", subject);
        if (nickname != null) authorization.put("nickname", nickname);
        CODES.put(code, authorization);
        var callback = get(browser, SocialProviders.callbackPath(provider)
            + "?code=" + code + "&state=" + authorization.get("state"));
        assertThat(location(callback)).endsWith(completion);
        assertThat(callback.headers().allValues("set-cookie")).anySatisfy(value ->
            assertThat(value).contains("interview_refresh=", "HttpOnly", "SameSite=Lax"));
        assertThat(callback.headers().allValues("set-cookie")).anySatisfy(value ->
            assertThat(value).contains("INTERVIEW_OAUTH=", "Max-Age=0"));
        assertThat(get(browser, "/api/v1/me").statusCode()).isEqualTo(401);

        var profile = browser.send(HttpRequest.newBuilder(URI.create(ORIGIN + "/api/v1/me"))
            .header("Authorization", "Bearer " + refresh(browser)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(profile.statusCode()).isEqualTo(200);
        var user = JSON.readTree(profile.body()).path("data");
        assertThat(user.path("social_providers").get(0).asString()).isEqualTo(provider.toUpperCase(java.util.Locale.ROOT));
        return user.path("id").asString();
    }

    private static String refresh(HttpClient browser) throws Exception {
        var csrf = JSON.readTree(get(browser, "/api/v1/auth/csrf").body()).path("data");
        var refresh = browser.send(HttpRequest.newBuilder(URI.create(ORIGIN + "/api/v1/auth/refresh"))
            .header("Origin", ORIGIN).header(csrf.path("header_name").asString(), csrf.path("token").asString())
            .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(refresh.statusCode()).isEqualTo(200);
        return JSON.readTree(refresh.body()).at("/data/access_token").asString();
    }

    private static Map<String, String> begin(HttpClient browser, String provider) throws Exception {
        return begin(browser, provider, "/history");
    }

    private static Map<String, String> begin(HttpClient browser, String provider, String next) throws Exception {
        var start = get(browser, "/api/v1/auth/" + provider + "/login?return_to=" + next);
        assertThat(start.statusCode()).isEqualTo(302);
        var destination = URI.create(location(start));
        assertThat(destination.getPath()).isEqualTo("/" + provider + "/authorize");
        var query = parameters(destination.getRawQuery());
        assertThat(query).containsEntry("code_challenge_method", "S256")
            .containsEntry("redirect_uri", ORIGIN + SocialProviders.callbackPath(provider));
        if ("naver".equals(provider)) {
            assertThat(query.get("scope").split(" ")).containsExactlyInAnyOrder("openid", "profile");
            assertThat(query).containsKey("nonce");
        }
        if ("kakao".equals(provider)) {
            assertThat(query).containsEntry("scope", "openid,profile_nickname").containsEntry("prompt", "login");
        }
        return query;
    }

    private static HttpClient browser() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private static HttpResponse<String> get(HttpClient browser, String path) throws Exception {
        return browser.send(HttpRequest.newBuilder(URI.create(ORIGIN + path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String location(HttpResponse<?> response) {
        return response.headers().firstValue("location").orElseThrow();
    }

    private static HttpServer startProvider() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", SocialLoginIntegrationTest::respond);
            server.start();
            return server;
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void respond(HttpExchange exchange) throws IOException {
        try (exchange) {
            String[] path = exchange.getRequestURI().getPath().split("/");
            byte[] body;
            try {
                body = switch (path[2]) {
                    case "jwks" -> JSON.writeValueAsBytes(new JWKSet(SIGNER.toPublicJWK()).toJSONObject());
                    case "token" -> JSON.writeValueAsBytes(token(exchange, path[1]));
                    case "me" -> JSON.writeValueAsBytes(Map.of("resultcode", "00", "response",
                        Map.of("id", "same-subject", "nickname", "테스트 사용자")));
                    default -> throw new IllegalArgumentException("unknown fake provider route");
                };
            } catch (Exception failure) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private static Map<String, Object> token(HttpExchange exchange, String provider) throws Exception {
        var fields = parameters(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        var authorization = CODES.remove(fields.get("code"));
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(fields.get("code_verifier").getBytes(StandardCharsets.US_ASCII)));
        if (!challenge.equals(authorization.get("code_challenge"))
                || !authorization.get("redirect_uri").equals(fields.get("redirect_uri"))) {
            throw new IllegalArgumentException("OAuth binding mismatch");
        }
        Map<String, Object> result = new LinkedHashMap<>(Map.of("access_token", "fake", "token_type", "Bearer", "expires_in", 600));
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(PROVIDER_ORIGIN + "/" + provider)
            .subject(authorization.get("subject")).audience(provider).issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300))).claim("nonce", authorization.get("nonce"));
        if (authorization.containsKey("nickname")) claims.claim("nickname", authorization.get("nickname"));
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNER.getKeyID()).build(), claims.build());
        jwt.sign(new RSASSASigner(SIGNER));
        result.put("id_token", jwt.serialize());
        return result;
    }

    private static Map<String, String> parameters(String encoded) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String field : encoded.split("&")) {
            String[] parts = field.split("=", 2);
            values.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
        }
        return values;
    }

    private static RSAKey key() {
        try {
            return new RSAKeyGenerator(2048).keyID("fake-provider").generate();
        } catch (JOSEException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static int randomPort() {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FakeRegistrations {
        @Bean
        @Primary
        SocialProviders fakeProviders() {
            Map<String, ClientRegistration> registrations = new LinkedHashMap<>();
            for (String provider : SocialProviders.SUPPORTED) {
                String issuer = PROVIDER_ORIGIN + "/" + provider;
                var builder = ClientRegistration.withRegistrationId(provider).clientId(provider).clientSecret("fake")
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri(ORIGIN + SocialProviders.callbackPath(provider))
                    .authorizationUri(issuer + "/authorize").tokenUri(issuer + "/token");
                builder.scope("openid").issuerUri(issuer).jwkSetUri(issuer + "/jwks");
                if ("naver".equals(provider)) builder.scope("openid", "profile").userInfoUri(issuer + "/me")
                    .userNameAttributeName("sub");
                registrations.put(provider, builder.build());
            }
            return new SocialProviders(registrations, ORIGIN);
        }
    }
}
