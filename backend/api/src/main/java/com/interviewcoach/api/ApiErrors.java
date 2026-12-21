package com.interviewcoach.api;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

// 컨트롤러가 직접 처리하지 않은 요청 형식 오류를 앱 오류 형식으로 돌려준다. 컨트롤러 안의 처리기가 항상 먼저 쓰인다.
// 이 처리기가 없으면 오류가 /error 로 넘어가 화면에 서버 연결 실패 문구가 보였다.
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
class ApiErrors {
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponses.Failure> unreadable() {
        return failure(400, "INVALID_JSON", "요청 형식을 확인해 주세요.");
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MissingRequestHeaderException.class,
        MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiResponses.Failure> invalidInput() {
        return failure(400, "INVALID_INPUT", "요청 값을 확인해 주세요.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiResponses.Failure> mediaType() {
        return failure(415, "UNSUPPORTED_MEDIA_TYPE", "요청 형식을 확인해 주세요.");
    }

    private static ResponseEntity<ApiResponses.Failure> failure(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(status, code, message));
    }
}
