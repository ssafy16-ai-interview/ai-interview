package com.interviewcoach.api.auth;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;

final class AccessTokens {
    private static final String ISSUER = "interview-api";
    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final boolean enabled;

    AccessTokens(JwtEncoder encoder, NimbusJwtDecoder decoder, AuthMapper mapper, boolean enabled) {
        this.encoder = encoder;
        this.decoder = decoder;
        this.enabled = enabled;
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(ISSUER), token -> {
            String userId = token.getSubject();
            Object sid = token.getClaims().get("sid");
            if (enabled && sid instanceof String family && isUuid(family) && isUuid(userId)
                    && mapper.activeFamily(family, userId, EmailAuthService.utc(Instant.now())) == 1) {
                return OAuth2TokenValidatorResult.success();
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        }));
    }

    JwtDecoder decoder() { return decoder; }
    boolean enabled() { return enabled; }

    void requireEnabled() {
        if (!enabled) throw new AuthFailure(503, "AUTH_UNAVAILABLE", "로그인 서비스가 아직 설정되지 않았어요.");
    }

    record TokenResponse(String access_token, String token_type, long expires_in) {}

    TokenResponse issue(EmailAuthService.Grant grant) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant limit = now.plusSeconds(900);
        Instant expires = grant.expires().isBefore(limit) ? grant.expires() : limit;
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(grant.userId())
            .id(UUID.randomUUID().toString()).claim("sid", grant.familyId()).issuedAt(now).expiresAt(expires).build();
        var token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims));
        return new TokenResponse(token.getTokenValue(), "Bearer", ChronoUnit.SECONDS.between(now, expires));
    }

    private static boolean isUuid(String value) {
        if (value == null || value.length() != 36) return false;
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
