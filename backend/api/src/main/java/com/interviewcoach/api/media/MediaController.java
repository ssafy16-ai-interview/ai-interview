package com.interviewcoach.api.media;

import com.interviewcoach.api.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class MediaController {
    private final MediaService media;
    private final ObjectProvider<LocalVideoStorage> localStorage;

    MediaController(MediaService media, ObjectProvider<LocalVideoStorage> localStorage) {
        this.media = media;
        this.localStorage = localStorage;
    }

    @PostMapping("/rounds/{id}/uploads")
    ResponseEntity<ApiResponses.Success<MediaService.UploadInit>> begin(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String id, @RequestBody MediaService.UploadRequest input) {
        return ApiResponses.success(201, media.begin(jwt.getSubject(), id, input));
    }

    @PutMapping(path = "/uploads/{id}/chunks/{sequence}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    ResponseEntity<ApiResponses.Success<MediaService.ChunkReceipt>> chunk(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String id, @PathVariable int sequence,
            @RequestHeader("X-Content-SHA256") String checksum, HttpServletRequest request) throws IOException {
        String user = jwt.getSubject();
        byte[] bytes = media.receiveChunk(user, id, sequence, checksum, request.getInputStream());
        return ApiResponses.success(200, media.put(user, id, sequence, checksum, bytes));
    }

    @GetMapping("/uploads/{id}")
    ResponseEntity<ApiResponses.Success<MediaService.UploadStatus>> status(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, media.status(jwt.getSubject(), id));
    }

    @PostMapping("/uploads/{id}/complete")
    ResponseEntity<ApiResponses.Success<MediaService.Saved>> complete(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String id, @RequestBody MediaService.Manifest input) {
        return ApiResponses.success(200, media.complete(jwt.getSubject(), id, input));
    }

    @GetMapping("/media/{id}/playback")
    ResponseEntity<ApiResponses.Success<MediaService.Playback>> playback(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, media.playback(jwt.getSubject(), id));
    }

    @GetMapping("/media/{id}/content")
    ResponseEntity<Resource> content(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        LocalVideoStorage local = localStorage.getIfAvailable();
        if (local == null) return ResponseEntity.notFound().build();
        var asset = media.playableAsset(jwt.getSubject(), id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType(asset.mime())).body(local.resource(asset.objectKey()));
    }

    @ExceptionHandler(MediaService.Failure.class)
    ResponseEntity<ApiResponses.Failure> failure(MediaService.Failure ex) {
        return ResponseEntity.status(ex.status).cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(ex.status, ex.code, ex.getMessage()));
    }
}
