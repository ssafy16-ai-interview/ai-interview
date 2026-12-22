package com.interviewcoach.api.auth;

import com.interviewcoach.api.ApiResponses;
import com.interviewcoach.api.session.SessionDeletion;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class AuthController {
    static final String COOKIE_PATH = "/api/v1/auth";
    static final String REFRESH_COOKIE = "interview_refresh";
    private final EmailAuthService auth;
    private final AccessTokens tokens;
    private final AuthMapper mapper;
    private final SocialAuth social;
    private final boolean secureCookie;

    AuthController(EmailAuthService auth, AccessTokens tokens, AuthMapper mapper, SocialAuth social,
            @Value("${AUTH_COOKIE_SECURE:true}") boolean secureCookie) {
        this.auth = auth;
        this.tokens = tokens;
        this.mapper = mapper;
        this.social = social;
        this.secureCookie = secureCookie;
    }

    record CsrfResponse(String token, String header_name) {}
    record UserResponse(String id, String display_name, String status, String email, List<String> social_providers) {
        static UserResponse from(AuthMapper.Profile profile, List<String> providers) {
            return new UserResponse(profile.id(), profile.displayName(), profile.status(), profile.email(), providers);
        }
    }

    @GetMapping("/auth/csrf")
    ResponseEntity<ApiResponses.Success<CsrfResponse>> csrf(CsrfToken token, HttpServletRequest request) {
        requireOrigin(request, false);
        return ApiResponses.success(200, new CsrfResponse(token.getToken(), token.getHeaderName()));
    }

    @GetMapping("/auth/social/confirmation")
    ResponseEntity<ApiResponses.Success<SocialAuth.AccountChoice>> accountChoice(HttpServletRequest request) {
        requireOrigin(request, false);
        return ApiResponses.success(200, social.accountChoice(request));
    }

    @PostMapping("/auth/social/confirmation")
    ResponseEntity<ApiResponses.Success<SocialAuth.AccountDecisionResult>> decideAccount(
            @RequestBody SocialAuth.AccountDecision decision, HttpServletRequest request, HttpServletResponse response) {
        requireOrigin(request, true);
        return ApiResponses.success(200, social.decide(request, response, decision));
    }

    @PostMapping("/auth/signup")
    ResponseEntity<ApiResponses.Success<UserResponse>> signup(@RequestBody EmailAuthService.Signup input,
            HttpServletRequest request) {
        requireOrigin(request, true);
        tokens.requireEnabled();
        return ApiResponses.success(201, UserResponse.from(auth.signup(input), List.of()));
    }

    @PostMapping("/auth/login")
    ResponseEntity<ApiResponses.Success<AccessTokens.TokenResponse>> login(@RequestBody EmailAuthService.Login input,
            @CookieValue(name = REFRESH_COOKIE, required = false) String existing, HttpServletRequest request,
            HttpServletResponse response) {
        requireOrigin(request, true);
        tokens.requireEnabled();
        return accept(auth.login(input, existing), response);
    }

    @PostMapping("/auth/refresh")
    ResponseEntity<ApiResponses.Success<AccessTokens.TokenResponse>> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String cookie, HttpServletRequest request,
            HttpServletResponse response) {
        requireOrigin(request, true);
        tokens.requireEnabled();
        var rotation = auth.rotate(cookie);
        if (rotation.grant() == null) {
            writeCookie(response, "", Duration.ZERO);
            throw new AuthFailure(401, rotation.reused() ? "REFRESH_REUSED" : "REFRESH_INVALID", "다시 로그인해 주세요.");
        }
        return accept(rotation.grant(), response);
    }

    @PostMapping("/auth/logout")
    ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie,
            HttpServletRequest request, HttpServletResponse response) {
        requireOrigin(request, true);
        auth.logout(cookie);
        writeCookie(response, "", Duration.ZERO);
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    @GetMapping("/me")
    ResponseEntity<ApiResponses.Success<UserResponse>> me(@AuthenticationPrincipal Jwt principal) {
        var user = mapper.profile(principal.getSubject());
        if (user == null) throw new AuthFailure(401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
        return ApiResponses.success(200, UserResponse.from(user, mapper.socialProviders(user.id())));
    }

    @PatchMapping("/me")
    ResponseEntity<ApiResponses.Success<UserResponse>> updateMe(@AuthenticationPrincipal Jwt principal,
        @RequestBody EmailAuthService.ProfileUpdate input) {
        var user = auth.updateProfile(principal.getSubject(), principal.getClaimAsString("sid"), input);
        return ApiResponses.success(200, UserResponse.from(user, mapper.socialProviders(user.id())));
    }

    @DeleteMapping("/me")
    ResponseEntity<ApiResponses.Success<SessionDeletion.Accepted>> removeMe(@AuthenticationPrincipal Jwt principal,
        @RequestHeader(name="Idempotency-Key", required=false) String key,
        @RequestBody EmailAuthService.AccountRemoval input, HttpServletResponse response) {
        var accepted = auth.removeAccount(principal.getSubject(), principal.getClaimAsString("sid"), key, input);
        writeCookie(response, "", Duration.ZERO);
        return ApiResponses.success(202, accepted);
    }

    private ResponseEntity<ApiResponses.Success<AccessTokens.TokenResponse>> accept(EmailAuthService.Grant grant,
            HttpServletResponse response) {
        var token = tokens.issue(grant);
        Duration remaining = Duration.between(Instant.now(), grant.expires());
        writeCookie(response, grant.refresh(), remaining.isNegative() ? Duration.ZERO : remaining);
        return ApiResponses.success(200, token);
    }

    private void writeCookie(HttpServletResponse response, String value, Duration maxAge) {
        writeRefreshCookie(response, value, maxAge, secureCookie);
    }

    static void writeRefreshCookie(HttpServletResponse response, String value, Duration maxAge, boolean secureCookie) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(REFRESH_COOKIE, value).path(COOKIE_PATH)
            .httpOnly(true).secure(secureCookie).sameSite("Lax").maxAge(maxAge).build().toString());
    }

    private static void requireOrigin(HttpServletRequest request, boolean required) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null && !required) return;
        String scheme = request.getScheme().toLowerCase(Locale.ROOT);
        int port = request.getServerPort();
        boolean defaultPort = (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80);
        String host = request.getServerName();
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) host = "[" + host + "]";
        String expected = scheme + "://" + host + (defaultPort ? "" : ":" + port);
        if (!expected.equalsIgnoreCase(origin)) throw new AuthFailure(403, "ORIGIN_DENIED", "허용되지 않은 출처예요.");
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ApiResponses.Failure> handleAuthFailure(AuthFailure ex) {
        return ResponseEntity.status(ex.status).header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(ApiResponses.failure(ex.status, ex.code, ex.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiResponses.Failure> invalidBody() {
        return ResponseEntity.badRequest().header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(ApiResponses.failure(400, "INVALID_JSON", "요청 형식을 확인해 주세요."));
    }
}
