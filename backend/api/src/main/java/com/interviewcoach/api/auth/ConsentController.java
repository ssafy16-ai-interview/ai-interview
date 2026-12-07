package com.interviewcoach.api.auth;

import com.interviewcoach.api.ApiResponses;
import java.time.ZoneOffset;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/consents")
class ConsentController {
    private static final String POLICY = "v2.0";
    private static final String RECORDING_POLICY = "video-storage-gcs-v1";
    private static final List<String> PURPOSES = List.of("RECORDING_STORAGE", "EXTERNAL_STT", "EXTERNAL_LLM", "CHAT_AI");
    private final AuthMapper accounts;
    private final ConsentMapper store;

    ConsentController(AuthMapper accounts, ConsentMapper store) {
        this.accounts = accounts;
        this.store = store;
    }

    record Change(String purpose, String policy_version, Boolean accepted) {}
    record Item(String purpose, String policy_version, boolean accepted, Instant recorded_at) {}
    record Current(String policy_version, List<Item> items) {}

    @GetMapping("/current")
    ResponseEntity<ApiResponses.Success<Current>> current(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponses.success(200, read(jwt.getSubject()));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponses.Success<Current>> record(@AuthenticationPrincipal Jwt jwt, @RequestBody Change input) {
        if (input.purpose() == null || !PURPOSES.contains(input.purpose()) || input.accepted() == null) {
            throw new AuthFailure(422, "INVALID_INPUT", "동의 항목을 확인해 주세요.");
        }
        if (!version(input.purpose()).equals(input.policy_version())) {
            throw new AuthFailure(422, "STALE_POLICY", "동의 내용을 새로 불러와 주세요.");
        }
        String user = jwt.getSubject();
        if (accounts.lockAccount(user) == null) throw new AuthFailure(401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
        store.record(UUID.randomUUID().toString(), user, input.purpose(), input.policy_version(), input.accepted());
        return ApiResponses.success(201, read(user));
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ApiResponses.Failure> problem(AuthFailure error) {
        return ResponseEntity.status(error.status).body(ApiResponses.failure(error.status, error.code, error.getMessage()));
    }

    private Current read(String user) {
        Map<String, ConsentMapper.Entry> latest = store.latest(user).stream()
            .collect(Collectors.toMap(ConsentMapper.Entry::purpose, Function.identity()));
        var items = PURPOSES.stream().map(purpose -> {
            var row = latest.get(purpose);
            String version = version(purpose);
            boolean accepted = row != null && version.equals(row.policyVersion()) && Boolean.TRUE.equals(row.accepted());
            return new Item(purpose, version, accepted, row == null ? null : row.recordedAt().toInstant(ZoneOffset.UTC));
        }).toList();
        return new Current(POLICY, items);
    }

    private static String version(String purpose) {
        return "RECORDING_STORAGE".equals(purpose) ? RECORDING_POLICY : POLICY;
    }
}
