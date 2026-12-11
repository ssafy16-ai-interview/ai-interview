package com.interviewcoach.api.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.zip.CRC32C;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

@Service
class MediaService {
    static final int MAX_CHUNK_BYTES = 8 * 1024 * 1024;
    static final int MP4_CHUNK_BYTES = 2 * 1024 * 1024;
    static final int MAX_CHUNKS = 100;
    static final long MAX_VIDEO_BYTES = 200L * 1024 * 1024;
    static final long MAX_MP4_BYTES = 300L * 1024 * 1024;
    private static final String CONSENT_VERSION = "video-storage-gcs-v1";
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final HexFormat HEX = HexFormat.of();
    private final MediaMapper mapper;
    private final VideoStorage storage;
    private final ApplicationEventPublisher events;

    MediaService(MediaMapper mapper, VideoStorage storage, ApplicationEventPublisher events) {
        this.mapper = mapper;
        this.storage = storage;
        this.events = events;
    }

    record UploadRequest(String kind, String mime_type, String consent_version, Long size_bytes) {}
    record UploadInit(String media_id, String upload_path_template, int max_chunk_bytes, int max_chunks, Instant expires_at) {}
    record ChunkReceipt(String media_id, int sequence, int byte_count, String sha256, boolean duplicate) {}
    record ManifestChunk(Integer sequence, String sha256) {}
    record Manifest(int expected_chunks, int duration_ms, List<ManifestChunk> manifest) {}
    record UploadStatus(String media_id, String status, List<Integer> received_sequences, List<Integer> missing_sequences,
                        Integer expected_chunks, long received_bytes) {}
    record Saved(String media_id, String status, long size_bytes, int duration_ms) {}
    record Playback(String media_id, String url, Instant expires_at, String mime_type, int duration_ms, boolean seekable) {}

    @Transactional
    UploadInit begin(String user, String round, UploadRequest request) {
        requireId(round);
        lockUser(user);
        var capture = mapper.lockCapture(round, user);
        if (capture == null) throw notFound();
        requireFinalizing(capture.status());
        if (!"ORIGINAL_VIDEO".equals(request.kind()) || capture.mime() == null || !capture.mime().equals(request.mime_type())) {
            throw new Failure(422, "UNSUPPORTED_MEDIA", "촬영을 시작할 때 선택한 영상 형식을 사용해 주세요.");
        }
        if (!CONSENT_VERSION.equals(request.consent_version())) {
            throw new Failure(422, "CONSENT_REQUIRED", "영상 저장 안내를 확인하고 동의해 주세요.");
        }
        boolean mp4 = "video/mp4".equals(request.mime_type());
        Long declaredSize = request.size_bytes();
        if (declaredSize != null && (declaredSize < 1 || declaredSize > (mp4 ? MAX_MP4_BYTES : MAX_VIDEO_BYTES))) {
            throw tooLarge();
        }
        storage.requireConfigured();
        String id = mapper.activeAsset(round);
        if (id == null) {
            id = UUID.randomUUID().toString();
            mapper.create(id, round, request.mime_type());
            mapper.recordConsent(UUID.randomUUID().toString(), user, CONSENT_VERSION);
            if (mp4) mapper.setMp4ChunkBytes(round,
                declaredSize != null && declaredSize > MAX_VIDEO_BYTES ? MAX_CHUNK_BYTES : MP4_CHUNK_BYTES);
            if (storage instanceof LocalVideoStorage) mapper.markLocalStorage(round);
        }
        var asset = mapper.findOwned(id, user);
        if (!"READY".equals(asset.status())) requireLiveUpload(asset);
        Integer planned = "video/mp4".equals(asset.mime()) ? mapper.mp4ChunkBytes(round) : null;
        return new UploadInit(id, "/api/v1/uploads/" + id + "/chunks/{sequence}",
            planned != null ? planned : MAX_CHUNK_BYTES, MAX_CHUNKS,
            utc(asset.uploadExpiresAt()));
    }

    byte[] receiveChunk(String user, String id, int sequence, String hash, InputStream input) {
        uploadAsset(user, id);
        if (sequence < 0 || sequence >= MAX_CHUNKS || !isHash(hash)) throw invalidManifest();
        byte[] bytes;
        try {
            bytes = input.readNBytes(MAX_CHUNK_BYTES + 1);
        } catch (IOException ex) {
            throw new Failure(400, "INVALID_UPLOAD_BODY", "영상 조각을 읽지 못했어요.");
        }
        if (bytes.length > MAX_CHUNK_BYTES) throw tooLarge();
        if (bytes.length == 0 || !hash.equals(HEX.formatHex(digest().digest(bytes)))) {
            throw new Failure(422, "CHECKSUM_MISMATCH", "영상 조각을 다시 보내 주세요.");
        }
        return bytes;
    }

    @Transactional
    ChunkReceipt put(String user, String id, int sequence, String hash, byte[] bytes) {
        lockUser(user);
        var asset = uploadAsset(user, id);
        var chunks = mapper.chunks(id);
        for (var existing : chunks) {
            if (existing.sequence() == sequence) {
                if (!existing.checksum().equals(hash)) {
                    throw new Failure(409, "CHUNK_CONFLICT", "이미 다른 내용으로 저장된 영상 조각이에요.");
                }
                return new ChunkReceipt(id, sequence, existing.byteCount(), hash, true);
            }
        }
        if (!"UPLOADING".equals(asset.status())) throw invalidState();
        long limit = "video/mp4".equals(asset.mime()) ? MAX_MP4_BYTES : MAX_VIDEO_BYTES;
        if (size(chunks) + bytes.length > limit) throw tooLarge();
        String key = "tmp/chunks/" + id + "/" + sequence + "-" + hash;
        storage.putChunk(key, bytes);
        mapper.saveChunk(id, sequence, key, hash, bytes.length);
        return new ChunkReceipt(id, sequence, bytes.length, hash, false);
    }

    private MediaMapper.Asset uploadAsset(String user, String id) {
        var asset = owned(user, id);
        requireFinalizing(asset.roundStatus());
        requireRecordingConsent(user);
        requireLiveUpload(asset);
        return asset;
    }

    @Transactional(readOnly = true)
    UploadStatus status(String user, String id) {
        var asset = owned(user, id);
        var chunks = mapper.chunks(id);
        var sequences = chunks.stream().map(MediaMapper.Chunk::sequence).toList();
        var missing = asset.expectedChunks() == null ? List.<Integer>of()
            : IntStream.range(0, asset.expectedChunks()).filter(i -> !sequences.contains(i)).boxed().toList();
        return new UploadStatus(id, asset.status(), sequences, missing, asset.expectedChunks(), size(chunks));
    }

    @Transactional
    Saved complete(String user, String id, Manifest input) {
        lockUser(user);
        var asset = owned(user, id);
        String manifestHash = validateManifest(input, asset.answerLimit());
        if ("READY".equals(asset.status())) {
            if (!manifestHash.equals(asset.manifestHash())) throw manifestConflict();
            return saved(asset);
        }
        requireFinalizing(asset.roundStatus());
        requireRecordingConsent(user);
        requireLiveUpload(asset);
        if (!"UPLOADING".equals(asset.status())) throw invalidState();
        var chunks = mapper.chunks(id);
        if (chunks.size() != input.expected_chunks()) throw manifestConflict();
        for (int i = 0; i < chunks.size(); i++) {
            var chunk = chunks.get(i);
            if (chunk.sequence() != i || !chunk.checksum().equals(input.manifest().get(i).sha256())) throw manifestConflict();
        }
        String key = "originals/" + id + (asset.mime().equals("video/mp4") ? ".mp4" : ".webm");
        String checksum = storeOriginal(key, asset.mime(), chunks);
        long size = size(chunks);
        mapper.ready(id, key, size, input.duration_ms(), checksum, manifestHash, chunks.size());
        mapper.saveDuration(asset.roundId(), input.duration_ms());
        events.publishEvent(new OriginalVideoStored(asset.roundId()));
        return new Saved(id, "READY", size, input.duration_ms());
    }

    @Transactional(readOnly = true)
    Playback playback(String user, String id) {
        var asset = playableAsset(user, id);
        Instant now = Instant.now();
        long remaining = Math.max(1, Duration.between(now, utc(asset.expiresAt())).toSeconds());
        Duration lifetime = Duration.ofSeconds(Math.min(remaining, MediaStorage.PLAYBACK_LIFETIME.toSeconds()));
        return new Playback(id, storage.playbackUrl(asset.objectKey(), lifetime), now.plus(lifetime),
            asset.mime(), asset.duration(), true);
    }

    MediaMapper.Asset playableAsset(String user, String id) {
        var asset = owned(user, id);
        if ("EXPIRED".equals(asset.status()) || !utc(asset.expiresAt()).isAfter(Instant.now().plusSeconds(1))) {
            throw expired();
        }
        if (!"READY".equals(asset.status())) throw new Failure(409, "MEDIA_NOT_READY", "영상 저장이 완료되면 재생할 수 있어요.");
        return asset;
    }

    private String storeOriginal(String key, String mime, List<MediaMapper.Chunk> chunks) {
        Path file = null;
        try {
            file = Files.createTempFile("interview-video-", ".upload");
            var checksum = digest();
            var crc32c = new CRC32C();
            try (var output = Files.newOutputStream(file)) {
                for (var chunk : chunks) {
                    try (InputStream input = storage.openChunk(chunk.key())) {
                        byte[] bytes = input.readNBytes(chunk.byteCount() + 1);
                        if (bytes.length != chunk.byteCount() || !chunk.checksum().equals(HEX.formatHex(digest().digest(bytes)))) {
                            throw manifestConflict();
                        }
                        checksum.update(bytes);
                        crc32c.update(bytes);
                        output.write(bytes);
                    }
                }
            }
            byte[] hash = checksum.digest();
            storage.putOriginal(key, mime, file, crc32c.getValue());
            return HEX.formatHex(hash);
        } catch (IOException ex) {
            throw new Failure(503, "STORAGE_UNAVAILABLE", "영상을 확정하지 못했어요. 잠시 후 다시 시도해 주세요.");
        } finally {
            if (file != null) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ex) {
                    // The OS may still hold a handle during shutdown.
                    file.toFile().deleteOnExit();
                }
            }
        }
    }

    private static String validateManifest(Manifest input, int limit) {
        int count = input.expected_chunks();
        if (count < 1 || count > MAX_CHUNKS || input.duration_ms() < 1 || input.duration_ms() > limit * 1000
                || input.manifest() == null || input.manifest().size() != count) {
            throw invalidManifest();
        }
        var canonical = new StringBuilder().append(input.duration_ms()).append(':');
        for (int i = 0; i < count; i++) {
            var chunk = input.manifest().get(i);
            if (chunk == null || chunk.sequence() == null || chunk.sequence() != i || !isHash(chunk.sha256())) throw invalidManifest();
            canonical.append(chunk.sha256());
        }
        return HEX.formatHex(digest().digest(canonical.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }

    private void lockUser(String user) {
        if (mapper.lockUser(user) == null) throw notFound();
    }

    private void requireRecordingConsent(String user) {
        if (!Boolean.TRUE.equals(mapper.recordingAllowed(user))) {
            throw new Failure(422, "CONSENT_REQUIRED", "영상 저장에 다시 동의해 주세요.");
        }
    }

    private MediaMapper.Asset owned(String user, String id) {
        requireId(id);
        var asset = mapper.findOwned(id, user);
        if (asset == null) throw notFound();
        return asset;
    }

    private static void requireId(String id) {
        try {
            if (!UUID.fromString(id).toString().equals(id)) throw notFound();
        } catch (IllegalArgumentException ex) {
            throw notFound();
        }
    }

    private static void requireFinalizing(String status) {
        if (!"FINALIZING".equals(status)) throw invalidState();
    }

    private static void requireLiveUpload(MediaMapper.Asset asset) {
        if (!asset.uploadExpiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC))) throw expired();
    }

    private static boolean isHash(String value) { return value != null && SHA256.matcher(value).matches(); }
    private static Instant utc(LocalDateTime time) { return time.toInstant(ZoneOffset.UTC); }
    private static long size(List<MediaMapper.Chunk> chunks) { return chunks.stream().mapToLong(MediaMapper.Chunk::byteCount).sum(); }
    private static Saved saved(MediaMapper.Asset asset) { return new Saved(asset.id(), asset.status(), asset.size(), asset.duration()); }
    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static Failure invalidState() { return new Failure(409, "INVALID_STATE", "이 답변의 영상을 업로드할 수 없는 상태예요."); }
    private static Failure notFound() { return new Failure(404, "NOT_FOUND", "영상을 찾을 수 없어요."); }
    private static Failure expired() { return new Failure(410, "MEDIA_EXPIRED", "영상의 저장 또는 재생 기간이 지났어요."); }
    private static Failure invalidManifest() { return new Failure(422, "INVALID_INPUT", "영상 길이와 조각 정보를 확인해 주세요."); }
    private static Failure manifestConflict() { return new Failure(409, "MANIFEST_CONFLICT", "영상 조각이 누락됐거나 저장된 내용과 달라요."); }
    private static Failure tooLarge() { return new Failure(413, "PAYLOAD_TOO_LARGE", "영상 업로드 크기 제한을 초과했어요."); }

    static final class Failure extends RuntimeException {
        final int status;
        final String code;

        Failure(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}
