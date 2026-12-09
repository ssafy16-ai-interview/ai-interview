package com.interviewcoach.api.vision;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * /internal/** 는 사용자 JWT 체인보다 먼저 이 체인이 받는다. 서비스 토큰은 JWT 가 아니라서
 * 사용자 체인의 Bearer 해석기에 걸리면 401 이 된다. 토큰 확인은 InternalController 가 한다.
 */
@Configuration(proxyBeanMethods = false)
class InternalSecurity {
    @Bean
    @Order(0)
    SecurityFilterChain internalFilterChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/internal/**")
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(requests -> requests
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/internal/v1/rounds/*/originals/*").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/internal/v1/rounds/*/observations",
                    "/internal/v1/rounds/*/transcripts").permitAll()
                .anyRequest().denyAll())
            .build();
    }
}
