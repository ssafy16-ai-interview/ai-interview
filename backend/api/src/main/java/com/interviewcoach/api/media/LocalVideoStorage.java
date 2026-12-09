package com.interviewcoach.api.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Component;

@Component
@Profile("mock-interview")
class LocalVideoStorage implements VideoStorage {
    private final Path root;

    LocalVideoStorage(@Value("${media.local.directory:}") String directory) {
        this.root = (directory.isBlank()
            ? Path.of(System.getProperty("java.io.tmpdir"), "ai-interview-local-media") : Path.of(directory))
            .toAbsolutePath().normalize();
    }

    @Override
    public void requireConfigured() {
        try {
            Files.createDirectories(root);
        } catch (IOException error) {
            throw unavailable();
        }
    }

    @Override
    public void putChunk(String key, byte[] bytes) {
        try {
            save(key, temporary -> Files.write(temporary, bytes));
        } catch (IOException error) {
            throw unavailable();
        }
    }

    @Override
    public void putOriginal(String key, String mime, Path file, long crc32c) throws IOException {
        save(key, temporary -> Files.copy(file, temporary, StandardCopyOption.REPLACE_EXISTING));
    }

    @Override
    public InputStream openChunk(String key) throws IOException {
        return Files.newInputStream(object(key));
    }

    @Override
    public String playbackUrl(String key, Duration lifetime) {
        String filename = object(key).getFileName().toString();
        return "/api/v1/media/" + filename.substring(0, filename.lastIndexOf('.')) + "/content";
    }

    FileSystemResource resource(String key) {
        var resource = new FileSystemResource(object(key));
        if (!resource.isReadable()) throw unavailable();
        return resource;
    }

    @Override
    public void remove(String key) throws IOException {
        Files.deleteIfExists(object(key));
    }

    private void save(String key, Write write) throws IOException {
        Path target = object(key);
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), "upload-", ".tmp");
        try {
            write.accept(temporary);
            if (Files.exists(target)) {
                if (Files.mismatch(target, temporary) != -1) throw unavailable();
            } else {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private Path object(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root) || path.equals(root)) throw unavailable();
        return path;
    }

    @FunctionalInterface
    private interface Write {
        void accept(Path path) throws IOException;
    }

    private static MediaService.Failure unavailable() {
        return new MediaService.Failure(503, "STORAGE_UNAVAILABLE", "로컬 영상 저장소를 사용할 수 없어요.");
    }
}
