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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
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
    private final SessionFlow flow;
    private final SessionDeletion deletions;

    SessionController(SessionService sessions, SessionHistory history, SessionFlow flow, SessionDeletion deletions) {
        this.sessions = sessions;
        this.history = history;
        this.flow = flow;
        this.deletions = deletions;
    }

    @DeleteMapping("/sessions/{id}")
    ResponseEntity<ApiResponses.Success<SessionDeletion.Accepted>> delete(@AuthenticationPrincipal Jwt jwt,
        @PathVariable String id, @RequestHeader(name="Idempotency-Key", required=false) String key) {
        return ApiResponses.success(202, deletions.request(jwt.getSubject(), id, key));
    }

    @GetMapping("/deletion-jobs/{id}")
    ResponseEntity<ApiResponses.Success<SessionDeletion.Status>> deletion(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, deletions.status(jwt.getSubject(), id));
    }

    @GetMapping("/rounds/{id}/followup-status")
    ResponseEntity<ApiResponses.Success<SessionFlow.Followup>> followup(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, flow.preview(jwt.getSubject(), id));
    }

    @PostMapping("/sessions/{id}/rounds")
    ResponseEntity<ApiResponses.Success<SessionService.RoundSummary>> addRound(@AuthenticationPrincipal Jwt jwt,
        @PathVariable String id, @RequestHeader(name = "Idempotency-Key", required = false) String key,
        @RequestBody JsonNode input) {
        var round = flow.add(jwt.getSubject(), id, key, input);
        return ResponseEntity.created(URI.create("/api/v1/rounds/" + round.id()))
            .cacheControl(CacheControl.noStore()).body(new ApiResponses.Success<>(round, UUID.randomUUID().toString()));
    }

    @PostMapping("/sessions/{id}/complete")
    ResponseEntity<ApiResponses.Success<SessionFlow.Completed>> complete(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, flow.complete(jwt.getSubject(), id));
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

    @PatchMapping("/sessions/{id}/notes")
    ResponseEntity<ApiResponses.Success<SessionService.Notes>> notes(@AuthenticationPrincipal Jwt jwt,
        @PathVariable String id, @RequestBody JsonNode input) {
        return ApiResponses.success(200, sessions.updateNotes(jwt.getSubject(), id, input));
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
