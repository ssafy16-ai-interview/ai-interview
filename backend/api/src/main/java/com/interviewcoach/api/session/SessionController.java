package com.interviewcoach.api.session;

import com.interviewcoach.api.ApiResponses;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1")
class SessionController {
    private final SessionService sessions;
    private final SessionHistory history;

    SessionController(SessionService sessions, SessionHistory history) {
        this.sessions = sessions;
        this.history = history;
    }

    @PostMapping("/sessions")
    ResponseEntity<ApiResponses.Success<SessionService.Created>> create(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Idempotency-Key", required = false) String key, @RequestBody JsonNode input) {
        var created = sessions.create(jwt.getSubject(), key, input);
        return ResponseEntity.created(URI.create("/api/v1/sessions/" + created.session().id()))
            .cacheControl(CacheControl.noStore())
            .body(new ApiResponses.Success<>(created, UUID.randomUUID().toString()));
    }

    @GetMapping("/sessions/{id}")
    ResponseEntity<ApiResponses.Success<SessionService.SessionDetail>> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, sessions.detail(jwt.getSubject(), id));
    }

    @GetMapping("/sessions")
    ResponseEntity<ApiResponses.Success<SessionHistory.Page>> history(@AuthenticationPrincipal Jwt jwt,
        @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") String limit,
        @RequestParam(required = false) String status, @RequestParam(name = "created_from", required = false) String from,
        @RequestParam(name = "created_to", required = false) String to) {
        return ApiResponses.success(200, history.list(jwt.getSubject(), cursor, limit, status, from, to));
    }

    @PostMapping("/rounds/{id}/cancel")
    ResponseEntity<ApiResponses.Success<SessionService.Cancelled>> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, sessions.cancel(jwt.getSubject(), id));
    }

    @PostMapping("/rounds/{id}/start")
    ResponseEntity<ApiResponses.Success<SessionService.CaptureStarted>> start(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String id, @RequestBody JsonNode input) {
        return ApiResponses.success(200, sessions.startCapture(jwt.getSubject(), id, input));
    }

    @PostMapping("/rounds/{id}/end-capture")
    ResponseEntity<ApiResponses.Success<SessionService.CaptureEnded>> endCapture(@AuthenticationPrincipal Jwt jwt,
            @PathVariable String id) {
        return ApiResponses.success(200, sessions.endCapture(jwt.getSubject(), id));
    }

    @ExceptionHandler(SessionService.Failure.class)
    ResponseEntity<ApiResponses.Failure> failure(SessionService.Failure ex) {
        return ResponseEntity.status(ex.status).cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(ex.status, ex.code, ex.getMessage(), ex.details));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponses.Failure> invalidBody() {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(400, "INVALID_JSON", "요청 형식을 확인해 주세요."));
    }
}
