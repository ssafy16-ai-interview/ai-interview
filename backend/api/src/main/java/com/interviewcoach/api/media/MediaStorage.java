package com.interviewcoach.api.media;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import jakarta.annotation.PreDestroy;

@Component
class MediaStorage {
    static final Duration PLAYBACK_LIFETIME = Duration.ofMinutes(5);
    private final String bucket;
    private final S3Client client;
    private final S3Presigner presigner;

    MediaStorage(@Value("${S3_BUCKET:}") String bucket, @Value("${AWS_REGION:}") String region) {
        this.bucket = bucket;
        if (bucket.isBlank() || region.isBlank()) {
            client = null;
            presigner = null;
        } else {
            client = S3Client.builder().region(Region.of(region))
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(45))
                    .apiCallAttemptTimeout(Duration.ofSeconds(20))).build();
            presigner = S3Presigner.builder().region(Region.of(region)).build();
        }
    }

    void requireConfigured() {
        if (client == null) throw unavailable();
    }

    void putChunk(String key, byte[] bytes) {
        put(key, "application/octet-stream", RequestBody.fromBytes(bytes), null);
    }

    void putOriginal(String key, String mime, Path file, String checksumBase64) {
        put(key, mime, RequestBody.fromFile(file), checksumBase64);
    }

    private void put(String key, String mime, RequestBody body, String checksumBase64) {
        requireConfigured();
        var request = PutObjectRequest.builder().bucket(bucket).key(key).contentType(mime);
        if (checksumBase64 != null) request.checksumSHA256(checksumBase64);
        try {
            client.putObject(request.build(), body);
        } catch (SdkException ex) {
            throw unavailable();
        }
    }

    InputStream openChunk(String key) {
        requireConfigured();
        try {
            return client.getObject(object(key));
        } catch (SdkException ex) {
            throw unavailable();
        }
    }

    String playbackUrl(String key, Duration lifetime) {
        requireConfigured();
        try {
            return presigner.presignGetObject(request -> request.signatureDuration(lifetime)
                .getObjectRequest(object(key))).url().toExternalForm();
        } catch (SdkException ex) {
            throw unavailable();
        }
    }

    private GetObjectRequest object(String key) {
        return GetObjectRequest.builder().bucket(bucket).key(key).build();
    }

    private static MediaService.Failure unavailable() {
        return new MediaService.Failure(503, "STORAGE_UNAVAILABLE", "영상 저장소에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
    }

    @PreDestroy
    void close() {
        if (client != null) {
            client.close();
            presigner.close();
        }
    }
}
