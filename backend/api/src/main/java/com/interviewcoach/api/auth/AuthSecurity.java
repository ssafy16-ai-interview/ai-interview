package com.interviewcoach.api.auth;

import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
    SecurityFilterChain securityFilterChain(HttpSecurity http, AccessTokens accessTokens,
            @Value("${AUTH_COOKIE_SECURE:true}") boolean secureCookie) throws Exception {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setHeaderName("X-CSRF-Token");
        csrf.setCookieCustomizer(cookie -> cookie.path(AuthController.COOKIE_PATH).httpOnly(true)
            .secure(secureCookie).sameSite("Lax"));
        var bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
        AuthenticationEntryPoint authenticationRequired = (request, response, ex) -> {
            bearerEntryPoint.commence(request, response, ex);
            AuthResponses.writeError(response, 401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
        };

        return http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .csrf(config -> config.csrfTokenRepository(csrf))
            .exceptionHandling(config -> config
                .authenticationEntryPoint(authenticationRequired)
                .accessDeniedHandler((request, response, ex) -> {
                    boolean invalidCsrf = ex instanceof org.springframework.security.web.csrf.CsrfException;
                    AuthResponses.writeError(response, 403, invalidCsrf ? "CSRF_INVALID" : "ACCESS_DENIED",
                        invalidCsrf ? "요청 확인에 실패했어요. 다시 시도해 주세요." : "접근할 수 없어요.");
                }))
            .oauth2ResourceServer(config -> config.authenticationEntryPoint(authenticationRequired)
                .jwt(jwt -> jwt.decoder(accessTokens.decoder())))
            .authorizeHttpRequests(requests -> requests
                .requestMatchers("/actuator/health", "/api/v1/auth/csrf", "/api/v1/auth/signup", "/api/v1/auth/login",
                    "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                .requestMatchers("/api/v1/me").authenticated()
                .anyRequest().denyAll())
            .build();
    }
}
