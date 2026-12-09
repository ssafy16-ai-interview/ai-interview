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

    public ResponseEntity<InputStreamResource> read(String round, String media, int revision) {
        var original = mapper.analysisOriginal(round, media, revision);
        if (original == null) return ResponseEntity.notFound().build();
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.valueOf("video/mp4")).contentLength(original.size())
                .body(new InputStreamResource(storage.openChunk(original.key())));
        } catch (IOException | MediaService.Failure failed) {
            return ResponseEntity.status(503).build();
        }
    }
}
