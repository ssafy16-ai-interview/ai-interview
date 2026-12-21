package com.interviewcoach.api.media;

import com.interviewcoach.api.session.SessionDeletion;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32C;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class MediaUploadIntegrationTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SIGNER = "media@test-project.iam.gserviceaccount.com";
    private static final Map<String, Stored> OBJECTS = new ConcurrentHashMap<>();
    private static final AtomicBoolean LOSE_CHUNK_REPLY = new AtomicBoolean(true);
    private static final AtomicReference<String> SIGNED = new AtomicReference<>();
    private static final AtomicBoolean FAIL_DELETE = new AtomicBoolean();
    private static HttpServer server;

    @Autowired JdbcTemplate sql;
    @Autowired MediaRetention retention;
    @Autowired SessionDeletion deletion;
    @LocalServerPort int port;
    private final String owner = id();
    private final String stranger = id();
    private final String session = id();
    private final String round = id();

    record Stored(byte[] body, String mime, String crc32c) {}

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        properties.add("JWT_SIGNING_KEY", () -> Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class StorageSetup {
        @Bean
        @Primary
        MediaStorage testCloudStorage() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", MediaUploadIntegrationTest::cloud);
            server.start();
            URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            return new MediaStorage(HttpClient.newHttpClient(), JSON, url, url, url, "test-bucket", SIGNER, "synthetic-access-token");
        }
    }

    @AfterAll
    static void shutdown() {
        if (server != null) server.stop(0);
    }

    @AfterEach
    void cleanup() {
        sql.update("DELETE t FROM deletion_tombstones t JOIN deletion_jobs j ON j.id=t.deletion_job_id WHERE j.target_id=?", session);
        sql.update("DELETE FROM deletion_jobs WHERE target_id=?", session);
        sql.update("DELETE c FROM upload_chunks c JOIN media_assets a ON c.media_id = a.id WHERE a.round_id = ?", round);
        sql.update("DELETE FROM media_assets WHERE round_id = ?", round);
        sql.update("DELETE FROM consent_records WHERE user_id = ?", owner);
        sql.update("DELETE FROM rounds WHERE id = ?", round);
        sql.update("DELETE FROM sessions WHERE id = ?", session);
        sql.update("DELETE FROM auth_token_families WHERE user_id IN (?, ?)", owner, stranger);
        sql.update("DELETE FROM users WHERE id IN (?, ?)", owner, stranger);
    }

    @Test
    void repeatedExpiryQueuesOneSessionDeletion() {
        account(owner);
        sql.update("""
            INSERT INTO sessions(id,user_id,settings_snapshot,policy_version,created_at,expires_at)
            VALUES (?,?,JSON_OBJECT(),'test',UTC_TIMESTAMP(6)-INTERVAL 366 DAY,UTC_TIMESTAMP(6)-INTERVAL 1 DAY)
            """, session, owner);

        deletion.expire(owner, session);
        deletion.expire(owner, session);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM deletion_jobs WHERE target_id=?", Integer.class, session))
            .isEqualTo(1);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(sql.queryForObject("SELECT status FROM deletion_jobs WHERE target_id=?", String.class, session))
                .isEqualTo("SUCCEEDED");
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM sessions WHERE id=?", Integer.class, session)).isZero();
        });
    }

    @Test
    void recoversLostCloudReplyAndPublishesOneOriginalForItsOwner(CapturedOutput output) throws Exception {
        String ownerToken = account(owner);
        String strangerToken = account(stranger);
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, owner);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot,
                question_category, rubric_snapshot, capture_config, stage_status, started_at, ended_at)
            VALUES (?, ?, ?, 1, 'ROOT', 'FINALIZING', '테스트 질문', 'GENERAL', JSON_OBJECT(),
                CAST('{"mode":"LOCAL_PREVIEW","video":{"mime_type":"video/webm"}}' AS JSON),
                JSON_OBJECT(), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """, round, session, owner);

        byte[] bytes = "합성 영상 데이터".getBytes(StandardCharsets.UTF_8);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        byte[] initiation = """
            {"kind":"ORIGINAL_VIDEO","mime_type":"video/webm","consent_version":"video-storage-gcs-v1"}
            """.getBytes(StandardCharsets.UTF_8);
        try (var client = HttpClient.newHttpClient()) {
            String start = "/rounds/" + round + "/uploads";
            assertThat(request(client, start, strangerToken, "POST", initiation, null).statusCode()).isEqualTo(404);
            var begin = request(client, start, ownerToken, "POST", initiation, null);
            assertThat(begin.statusCode()).isEqualTo(201);
            String media = data(begin).path("media_id").asString();
            assertThat(data(request(client, start, ownerToken, "POST", initiation, null)).path("media_id").asString())
                .isEqualTo(media);
            String chunk = "/uploads/" + media + "/chunks/0";
            assertThat(request(client, chunk, ownerToken, "PUT", bytes, sha).statusCode()).isEqualTo(503);
            assertThat(request(client, chunk, ownerToken, "PUT", bytes, sha).statusCode()).isEqualTo(200);
            assertThat(data(request(client, chunk, ownerToken, "PUT", bytes, sha)).path("duplicate").asBoolean()).isTrue();
            byte[] manifest = ("""
                {"expected_chunks":1,"duration_ms":750,"manifest":[{"sequence":0,"sha256":"%s"}]}
                """).formatted(sha).getBytes(StandardCharsets.UTF_8);
            String complete = "/uploads/" + media + "/complete";
            assertThat(data(request(client, complete, ownerToken, "POST", manifest, null)).path("status").asString())
                .isEqualTo("READY");
            assertThat(request(client, complete, ownerToken, "POST", manifest, null).statusCode()).isEqualTo(200);
            String original = "originals/" + media + ".webm";
            assertThat(sql.queryForObject("SELECT object_key FROM media_assets WHERE id=? AND status='READY'",
                String.class, media)).isEqualTo(original);
            assertThat(sql.queryForObject("SELECT count(*) FROM consent_records WHERE user_id=?", Integer.class, owner)).isEqualTo(1);
            assertThat(OBJECTS.get(original).body()).isEqualTo(bytes);

            String playback = "/media/" + media + "/playback";
            assertThat(request(client, playback, strangerToken, "GET", null, null).statusCode()).isEqualTo(404);
            assertThat(SIGNED.get()).isNull();
            var signed = request(client, playback, ownerToken, "GET", null, null);
            assertThat(signed.statusCode()).isEqualTo(200);
            assertThat(data(signed).path("url").asString()).startsWith("https://storage.googleapis.com/test-bucket/" + original + "?")
                .contains("X-Goog-Expires=300", "X-Goog-Signature=010203");
            assertThat(SIGNED.get()).startsWith("GOOG4-RSA-SHA256\n").contains("/auto/storage/goog4_request\n");

            sql.update("""
                UPDATE media_assets SET created_at=UTC_TIMESTAMP(6)-INTERVAL 31 DAY,
                    expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY WHERE id=?
                """, media);
            sql.update("""
                UPDATE upload_chunks SET received_at=UTC_TIMESTAMP(6)-INTERVAL 2 DAY,
                    expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 DAY WHERE media_id=?
                """, media);
            FAIL_DELETE.set(true);
            retention.expireMedia();
            assertThat(OBJECTS).containsKey(original);
            // 운영에서 권한 부족(403)을 로그만 보고 알 수 없었다. 저장소 응답 코드가 경고에 남아야 한다.
            assertThat(output).contains("Could not purge expired media", "HTTP 503");
            assertThat(request(client, playback, ownerToken, "GET", null, null).statusCode()).isEqualTo(410);
            retention.expireMedia();
            retention.expireMedia();
            assertThat(OBJECTS).doesNotContainKeys(original, "tmp/chunks/" + media + "/0-" + sha);
            assertThat(sql.queryForObject("SELECT status FROM media_assets WHERE id=?", String.class, media)).isEqualTo("EXPIRED");
            assertThat(request(client, "/sessions/" + session, ownerToken, "GET", null, null).statusCode()).isEqualTo(200);

            String asset = id();
            String audio = "derived/" + asset;
            OBJECTS.put(audio, new Stored(bytes, "audio/webm", ""));
            sql.update("""
                INSERT INTO media_assets(id,round_id,kind,mime_type,object_key,status,size_bytes,duration_ms,checksum)
                VALUES(?,?,'AUDIO','audio/webm',?,'READY',?,750,?)
                """, asset, round, audio, bytes.length, sha);
            assertThat(request(client, "/sessions/" + session, ownerToken, "DELETE", null, null).statusCode()).isEqualTo(202);
            assertThat(request(client, "/sessions/" + session, ownerToken, "GET", null, null).statusCode()).isEqualTo(404);
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                assertThat(sql.queryForObject("SELECT status FROM deletion_jobs WHERE target_id=?", String.class, session))
                    .isEqualTo("SUCCEEDED");
                assertThat(OBJECTS).doesNotContainKey(audio);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM sessions WHERE id=?", Integer.class, session)).isZero();
            });
        }
    }

    private static void cloud(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!"Bearer synthetic-access-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                reply(exchange, 401, new byte[0]);
                return;
            }
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith(":signBlob")) {
                String input = JSON.readTree(exchange.getRequestBody().readAllBytes()).path("payload").asString();
                SIGNED.set(new String(Base64.getDecoder().decode(input), StandardCharsets.UTF_8));
                reply(exchange, 200, JSON.writeValueAsBytes(Map.of("signedBlob", "AQID")));
            } else if (path.startsWith("/upload/")) {
                String query = exchange.getRequestURI().getRawQuery();
                if (!query.contains("ifGenerationMatch=0&name=")) {
                    reply(exchange, 400, new byte[0]);
                    return;
                }
                String key = URLDecoder.decode(query.substring(query.indexOf("&name=") + 6), StandardCharsets.UTF_8);
                byte[] bytes = exchange.getRequestBody().readAllBytes();
                var crc = new CRC32C();
                crc.update(bytes);
                String sum = Base64.getEncoder().encodeToString(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
                if (!("crc32c=" + sum).equals(exchange.getRequestHeaders().getFirst("X-Goog-Hash"))) {
                    reply(exchange, 400, new byte[0]);
                    return;
                }
                var stored = new Stored(bytes, exchange.getRequestHeaders().getFirst("Content-Type"), sum);
                if (OBJECTS.putIfAbsent(key, stored) != null) reply(exchange, 412, new byte[0]);
                else if (key.startsWith("tmp/") && LOSE_CHUNK_REPLY.getAndSet(false)) reply(exchange, 502, new byte[0]);
                else info(exchange, key, stored);
            } else {
                String key = path.substring(path.indexOf("/o/") + 3);
                if ("DELETE".equals(exchange.getRequestMethod())) {
                    if (FAIL_DELETE.getAndSet(false)) reply(exchange, 503, new byte[0]);
                    else reply(exchange, OBJECTS.remove(key) == null ? 404 : 204, new byte[0]);
                    return;
                }
                Stored stored = OBJECTS.get(key);
                if (stored == null) reply(exchange, 404, new byte[0]);
                else if ("alt=media".equals(exchange.getRequestURI().getQuery())) reply(exchange, 200, stored.body());
                else info(exchange, key, stored);
            }
        }
    }

    private static void info(HttpExchange exchange, String key, Stored stored) throws IOException {
        reply(exchange, 200, JSON.writeValueAsBytes(Map.of("name", key, "contentType", stored.mime(),
            "size", Integer.toString(stored.body().length), "crc32c", stored.crc32c())));
    }

    private static void reply(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length != 0) exchange.getResponseBody().write(body);
    }

    private String account(String user) {
        String family = id();
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO auth_token_families (id, user_id, expires_at) VALUES (?, ?, UTC_TIMESTAMP(6) + INTERVAL 1 DAY)",
            family, user);
        var encoder = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256")).build();
        var claims = JwtClaimsSet.builder().issuer("interview-api").subject(user).claim("sid", family)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private HttpResponse<String> request(HttpClient client, String path, String token, String method, byte[] body, String sha)
        throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Authorization", "Bearer " + token);
        if (body != null) request.header("Content-Type", sha == null ? "application/json" : "application/octet-stream");
        if (sha != null) request.header("X-Content-SHA256", sha);
        if ("DELETE".equals(method)) request.header("Idempotency-Key", "media-purge-test");
        return client.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body))
            .build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode data(HttpResponse<String> response) {
        return JSON.readTree(response.body()).path("data");
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
