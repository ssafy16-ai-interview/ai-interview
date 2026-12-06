package com.interviewcoach.api;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

public final class ApiResponses {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Success<T>(T data, String request_id) {}
    public record Error(String code, String message, boolean retryable, Map<String, Object> details) {}
    public record Failure(Error error, String request_id) {}

    public static <T> ResponseEntity<Success<T>> success(int status, T data) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(new Success<>(data, UUID.randomUUID().toString()));
    }

    public static Failure failure(int status, String code, String message) {
        return failure(status, code, message, Map.of());
    }

    public static Failure failure(int status, String code, String message, Map<String, Object> details) {
        return new Failure(new Error(code, message, status == 503, details), UUID.randomUUID().toString());
    }

    public static void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        JSON.writeValue(response.getOutputStream(), failure(status, code, message));
    }
}
