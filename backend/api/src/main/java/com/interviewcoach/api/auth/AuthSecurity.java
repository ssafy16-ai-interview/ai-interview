package com.interviewcoach.api.auth;

import com.interviewcoach.api.ApiResponses;
import jakarta.servlet.DispatcherType;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration(proxyBeanMethods = false)
class AuthSecurity {
    @Bean
    PasswordEncoder emailPasswordEncoder() {
        return Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    AccessTokens accessTokens(@Value("${JWT_SIGNING_KEY:}") String configuredKey, AuthMapper mapper) {
        byte[] key;
        try {
            key = Base64.getUrlDecoder().decode(configuredKey.isBlank() ? EmailAuthService.randomToken() : configuredKey);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("JWT_SIGNING_KEY must be a base64url value");
        }
        if (key.length < 32) throw new IllegalStateException("JWT_SIGNING_KEY must contain at least 32 decoded bytes");
        SecretKey secret = new SecretKeySpec(key, "HmacSHA256");
        return new AccessTokens(NimbusJwtEncoder.withSecretKey(secret).build(),
            NimbusJwtDecoder.withSecretKey(secret).build(), mapper, !configuredKey.isBlank());
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AccessTokens accessTokens, SocialAuth social,
            @Value("${AUTH_COOKIE_SECURE:true}") boolean secureCookie) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setHeaderName("X-CSRF-Token");
        csrf.setCookieCustomizer(cookie -> cookie.path(AuthController.COOKIE_PATH).httpOnly(true)
            .secure(secureCookie).sameSite("Lax"));
        var bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
        var routes = PathPatternRequestMatcher.withDefaults();
        var startCapture = routes.matcher(HttpMethod.POST, "/api/v1/rounds/{roundId}/start");
        var endCapture = routes.matcher(HttpMethod.POST, "/api/v1/rounds/{roundId}/end-capture");
        var visionTicket = routes.matcher(HttpMethod.POST, "/api/v1/rounds/{roundId}/vision-ticket");
        var beginUpload = routes.matcher(HttpMethod.POST, "/api/v1/rounds/{roundId}/uploads");
        var uploadChunk = routes.matcher(HttpMethod.PUT, "/api/v1/uploads/{mediaId}/chunks/{sequence}");
        var completeUpload = routes.matcher(HttpMethod.POST, "/api/v1/uploads/{mediaId}/complete");
        var addRound = routes.matcher(HttpMethod.POST, "/api/v1/sessions/{sessionId}/rounds");
        var finishSession = routes.matcher(HttpMethod.POST, "/api/v1/sessions/{sessionId}/complete");
        var saveNotes = routes.matcher(HttpMethod.PATCH, "/api/v1/sessions/{sessionId}/notes");
        var deleteSession = routes.matcher(HttpMethod.DELETE, "/api/v1/sessions/{sessionId}");
        var updateProfile = routes.matcher(HttpMethod.PATCH, "/api/v1/me");
        var deleteAccount = routes.matcher(HttpMethod.DELETE, "/api/v1/me");
        var updateConsent = routes.matcher(HttpMethod.POST, "/api/v1/consents");
        var createConversation = routes.matcher(HttpMethod.POST, "/api/v1/chat/conversations");
        var sendMessage = routes.matcher(HttpMethod.POST, "/api/v1/chat/conversations/{id}/messages");
        var analyzePosting = routes.matcher(HttpMethod.POST, "/api/v1/preparation/posting-analysis");
        AuthenticationEntryPoint authenticationRequired = (request, response, ex) -> {
            bearerEntryPoint.commence(request, response, ex);
            ApiResponses.writeError(response, 401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
        };

        social.configure(http);
        return http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .csrf(config -> config.csrfTokenRepository(csrf).ignoringRequestMatchers(
                routes.matcher(HttpMethod.POST, "/api/v1/sessions"),
                routes.matcher(HttpMethod.POST, "/api/v1/rounds/{roundId}/cancel"), startCapture, endCapture,
                visionTicket, beginUpload, uploadChunk, completeUpload, addRound, finishSession, saveNotes, deleteSession,
                updateProfile, deleteAccount, updateConsent, createConversation, sendMessage, analyzePosting))
            .exceptionHandling(config -> config
                .authenticationEntryPoint(authenticationRequired)
                .accessDeniedHandler((request, response, ex) -> {
                    boolean invalidCsrf = ex instanceof org.springframework.security.web.csrf.CsrfException;
                    ApiResponses.writeError(response, 403, invalidCsrf ? "CSRF_INVALID" : "ACCESS_DENIED",
                        invalidCsrf ? "요청 확인에 실패했어요. 다시 시도해 주세요." : "접근할 수 없어요.");
                }))
            .oauth2ResourceServer(config -> config.authenticationEntryPoint(authenticationRequired)
                .jwt(jwt -> jwt.decoder(accessTokens.decoder())))
            .authorizeHttpRequests(requests -> requests
                .requestMatchers("/actuator/health", "/api/v1/auth/csrf", "/api/v1/auth/signup", "/api/v1/auth/login",
                    "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                .requestMatchers(routes.matcher(HttpMethod.GET, "/api/v1/auth/providers"),
                    routes.matcher(HttpMethod.GET, "/api/v1/auth/social/confirmation"),
                    routes.matcher(HttpMethod.POST, "/api/v1/auth/social/confirmation"),
                    routes.matcher(HttpMethod.GET, "/api/v1/auth/{provider}/login"),
                    routes.matcher(HttpMethod.GET, "/api/v1/auth/{provider}/callback")).permitAll()
                .requestMatchers("/api/v1/me", "/api/v1/consents/current").authenticated()
                .requestMatchers(updateConsent).authenticated()
                .requestMatchers(analyzePosting).authenticated()
                .requestMatchers(createConversation, sendMessage,
                    routes.matcher(HttpMethod.GET, "/api/v1/chat/conversations"),
                    routes.matcher(HttpMethod.GET, "/api/v1/chat/conversations/{id}/messages"),
                    routes.matcher(HttpMethod.GET, "/api/v1/chat/messages/{id}"),
                    routes.matcher(HttpMethod.GET, "/api/v1/chat/messages/{id}/citations")).authenticated()
                .requestMatchers(routes.matcher(HttpMethod.POST, "/api/v1/sessions"),
                    routes.matcher(HttpMethod.GET, "/api/v1/sessions"),
                    routes.matcher(HttpMethod.GET, "/api/v1/sessions/{sessionId}"),
                    routes.matcher(HttpMethod.GET, "/api/v1/rounds/{roundId}/status"),
                    routes.matcher(HttpMethod.GET, "/api/v1/rounds/{roundId}/report"),
                    routes.matcher(HttpMethod.GET, "/api/v1/rounds/{roundId}/transcript"),
                    routes.matcher(HttpMethod.GET, "/api/v1/rounds/{roundId}/followup-status"),
                    routes.matcher(HttpMethod.GET, "/api/v1/deletion-jobs/{jobId}"),
                    addRound, finishSession, saveNotes, deleteSession,
                    routes.matcher(HttpMethod.GET, "/api/v1/uploads/{mediaId}"),
                    routes.matcher(HttpMethod.GET, "/api/v1/media/{mediaId}/playback"),
                    routes.matcher(HttpMethod.GET, "/api/v1/media/{mediaId}/content"),
                    beginUpload, uploadChunk, completeUpload,
                    routes.matcher(HttpMethod.POST, "/api/v1/rounds/{roundId}/cancel"), startCapture, endCapture,
                    visionTicket).authenticated()
                // 처리하지 못한 예외의 오류 응답(/error 디스패치)까지 막으면 500도 403으로 바뀐다. 기본 오류 본문에는 스택이 없다.
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .anyRequest().denyAll())
            .build();
    }
}
