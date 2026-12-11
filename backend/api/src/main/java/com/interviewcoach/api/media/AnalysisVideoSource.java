package com.interviewcoach.api.media;

import java.io.IOException;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Service
public class AnalysisVideoSource {
    private final MediaMapper mapper;
    private final VideoStorage storage;

    AnalysisVideoSource(MediaMapper mapper, VideoStorage storage) {
        this.mapper = mapper;
        this.storage = storage;
    }

    public boolean available(String round, String media, int revision) {
        return mapper.analysisOriginal(round, media, revision) != null;
    }

    public boolean canPreload(String round, String media, int revision, long bytes, int chunkBytes) {
        if (bytes < 1 || bytes > MediaService.MAX_MP4_BYTES || bytes > (long) chunkBytes * MediaService.MAX_CHUNKS
                || mapper.analysisUpload(round, media, revision) == null) {
            return false;
        }
        Integer planned = mapper.mp4ChunkBytes(round);
        return chunkBytes == (planned != null ? planned : MediaService.MAX_CHUNK_BYTES);
    }

    public ResponseEntity<InputStreamResource> staged(String round, String media, int revision, int sequence) {
        var upload = mapper.analysisUpload(round, media, revision);
        if (upload == null || sequence < -1 || sequence >= MediaService.MAX_CHUNKS) return ResponseEntity.notFound().build();
        if (sequence == -1) {
            return !"READY".equals(upload.status()) ? pending() : ResponseEntity.ok()
                .header("X-Original-SHA256", upload.checksum())
                .header("X-Original-Bytes", Long.toString(upload.size()))
                .cacheControl(CacheControl.noStore()).build();
        }
        var chunk = mapper.analysisChunk(media, sequence);
        if (chunk == null) return "UPLOADING".equals(upload.status()) ? pending() : ResponseEntity.notFound().build();
        return bytes(chunk.key(), chunk.byteCount(), MediaType.APPLICATION_OCTET_STREAM);
    }

    private static ResponseEntity<InputStreamResource> pending() {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    public ResponseEntity<InputStreamResource> read(String round, String media, int revision) {
        var original = mapper.analysisOriginal(round, media, revision);
        if (original == null) return ResponseEntity.notFound().build();
        return bytes(original.key(), original.size(), MediaType.valueOf("video/mp4"));
    }

    private ResponseEntity<InputStreamResource> bytes(String key, long size, MediaType type) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(type).contentLength(size)
                .body(new InputStreamResource(storage.openChunk(key)));
        } catch (IOException | MediaService.Failure failed) {
            return ResponseEntity.status(503).build();
        }
    }
}
