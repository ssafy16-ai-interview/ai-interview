package com.interviewcoach.api.media;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HexFormat;
import java.util.zip.CRC32C;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("!mock-interview")
class MediaStorage implements VideoStorage {
    static final Duration PLAYBACK_LIFETIME = Duration.ofMinutes(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(35);
    private static final String STORAGE_HOST = "storage.googleapis.com";
    private static final String ALGORITHM = "GOOG4-RSA-SHA256";
    private static final DateTimeFormatter SIGNING_TIME = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
        .withZone(ZoneOffset.UTC);

    private final HttpClient client;
    private final JsonMapper json;
    private final URI storage;
    private final URI iam;
    private final URI metadata;
    private final String bucket;
    private final String signer;
    private final String localToken;
    private String cachedToken;
    private Instant refreshAfter = Instant.EPOCH;

    @Autowired
    MediaStorage(JsonMapper json, @Value("${media.gcs.bucket:}") String bucket,
                 @Value("${media.gcs.signer:}") String signer, @Value("${media.gcs.access-token:}") String token) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), json,
            URI.create("https://" + STORAGE_HOST), URI.create("https://iamcredentials.googleapis.com"),
            URI.create("http://169.254.169.254/computeMetadata/v1/instance/service-accounts/default/token"),
            bucket, signer, token);
    }

    MediaStorage(HttpClient client, JsonMapper json, URI storage, URI iam, URI metadata,
                 String bucket, String signer, String localToken) {
        this.client = client;
        this.json = json;
        this.storage = storage;
        this.iam = iam;
        this.metadata = metadata;
        this.bucket = bucket;
        this.signer = signer;
        this.localToken = localToken;
    }

    public void requireConfigured() {
        if (bucket.isBlank() || signer.isBlank()) throw unavailable();
    }

    public void putChunk(String key, byte[] bytes) {
        var checksum = new CRC32C();
        checksum.update(bytes);
        put(key, "application/octet-stream", HttpRequest.BodyPublishers.ofByteArray(bytes), checksum.getValue());
    }

    public void putOriginal(String key, String mime, Path file, long crc32c) throws IOException {
        put(key, mime, HttpRequest.BodyPublishers.ofFile(file), crc32c);
    }

    private void put(String key, String mime, HttpRequest.BodyPublisher body, long checksum) {
        requireConfigured();
        String crc32c = Base64.getEncoder().encodeToString(ByteBuffer.allocate(4).putInt((int) checksum).array());
        URI uri = storage.resolve("/upload/storage/v1/b/" + encode(bucket) + "/o?uploadType=media"
            + "&ifGenerationMatch=0&name=" + encode(key));
        var response = send(authenticated(uri).header("Content-Type", mime)
            .header("X-Goog-Hash", "crc32c=" + crc32c).POST(body).build(), HttpResponse.BodyHandlers.ofString());
        // The previous request may have reached GCS even if the client or DB lost its response.
        if (response.statusCode() == 412) {
            response = send(authenticated(object(key)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
        JsonNode saved = responseJson(response);
        if (!key.equals(saved.path("name").asString())
            || !mime.equals(saved.path("contentType").asString())
            || !Long.toString(body.contentLength()).equals(saved.path("size").asString())
            || !crc32c.equals(saved.path("crc32c").asString())) {
            throw unavailable();
        }
    }

    public InputStream openChunk(String key) throws IOException {
        requireConfigured();
        var response = send(authenticated(URI.create(object(key) + "?alt=media")).GET().build(),
            HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw unavailable();
        }
        return response.body();
    }

    public String playbackUrl(String key, Duration lifetime) {
        requireConfigured();
        String timestamp = SIGNING_TIME.format(Instant.now());
        String scope = timestamp.substring(0, 8) + "/auto/storage/goog4_request";
        String path = "/" + encode(bucket) + "/" + encode(key).replace("%2F", "/");
        String query = "X-Goog-Algorithm=" + ALGORITHM + "&X-Goog-Credential=" + encode(signer + "/" + scope)
            + "&X-Goog-Date=" + timestamp + "&X-Goog-Expires=" + lifetime.toSeconds() + "&X-Goog-SignedHeaders=host";
        String canonical = String.join("\n", "GET", path, query, "host:" + STORAGE_HOST + "\n", "host", "UNSIGNED-PAYLOAD");
        String toSign = String.join("\n", ALGORITHM, timestamp, scope, sha256(canonical));
        URI signing = iam.resolve("/v1/projects/-/serviceAccounts/" + encode(signer) + ":signBlob");
        String payload = json.writeValueAsString(json.createObjectNode().put("payload",
            Base64.getEncoder().encodeToString(toSign.getBytes(StandardCharsets.UTF_8))));
        JsonNode signed = responseJson(send(authenticated(signing).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString()));
        String blob = signed.path("signedBlob").asString("");
        if (blob.isBlank()) throw unavailable();
        try {
            String signature = HexFormat.of().formatHex(Base64.getDecoder().decode(blob));
            return "https://" + STORAGE_HOST + path + "?" + query + "&X-Goog-Signature=" + signature;
        } catch (IllegalArgumentException malformed) {
            throw unavailable();
        }
    }

    private URI object(String key) {
        return storage.resolve("/storage/v1/b/" + encode(bucket) + "/o/" + encode(key));
    }

    @Override
    public void remove(String key) throws IOException {
        requireConfigured();
        int status = send(authenticated(object(key)).DELETE().build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        // 삭제는 백그라운드 정리에서만 부른다. 권한 부족(403)과 일시 장애(5xx)를 로그로 구분하도록 응답 코드를 남긴다.
        if (status != 204 && status != 404) throw new IOException("Storage delete returned HTTP " + status);
    }

    private HttpRequest.Builder authenticated(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT).header("Authorization", "Bearer " + token());
    }

    private synchronized String token() {
        if (!localToken.isBlank()) return localToken;
        Instant now = Instant.now();
        if (now.isBefore(refreshAfter)) return cachedToken;
        var request = HttpRequest.newBuilder(metadata).timeout(Duration.ofSeconds(5))
            .header("Metadata-Flavor", "Google").GET().build();
        var response = send(request, HttpResponse.BodyHandlers.ofString());
        if (!"Google".equals(response.headers().firstValue("Metadata-Flavor").orElse(""))) throw unavailable();
        JsonNode value = responseJson(response);
        String token = value.path("access_token").asString("");
        long seconds = value.path("expires_in").asLong(0);
        if (token.isBlank() || seconds <= 0) throw unavailable();
        cachedToken = token;
        refreshAfter = now.plusSeconds(Math.max(0, seconds - 60));
        return token;
    }

    private JsonNode responseJson(HttpResponse<String> response) {
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw unavailable();
        try {
            JsonNode value = json.readTree(response.body());
            if (value == null || !value.isObject()) throw unavailable();
            return value;
        } catch (JacksonException malformed) {
            throw unavailable();
        }
    }

    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        try {
            return client.send(request, handler);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException unavailable) {
            throw unavailable();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20").replace("*", "%2A").replace("%7E", "~");
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static MediaService.Failure unavailable() {
        return new MediaService.Failure(503, "STORAGE_UNAVAILABLE", "영상 저장소에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
    }
}
