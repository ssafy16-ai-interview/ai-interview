package com.interviewcoach.api.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;

interface VideoStorage {
    void requireConfigured();
    void putChunk(String key, byte[] bytes);
    void putOriginal(String key, String mime, Path file, long crc32c) throws IOException;
    InputStream openChunk(String key) throws IOException;
    String playbackUrl(String key, Duration lifetime);
    void remove(String key) throws IOException;
}
