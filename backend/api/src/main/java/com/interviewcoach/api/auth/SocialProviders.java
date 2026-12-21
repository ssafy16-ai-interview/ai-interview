package com.interviewcoach.api.auth;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

@Component
class SocialProviders implements ClientRegistrationRepository {
    static final String AUTH = "/api/v1/auth";
    static final List<String> SUPPORTED = List.of("google", "naver", "kakao");
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");
    private final Map<String, ClientRegistration> registrations;
    private final String baseUrl;

    @Autowired
    SocialProviders(Environment environment) {
        Map<String, ClientRegistration> active = new LinkedHashMap<>();
        String configuredBase = environment.getProperty("AUTH_OAUTH_BASE_URL", "").strip();
        for (String provider : SUPPORTED) {
            String prefix = switch (provider) {
                case "google" -> "OIDC";
                case "naver" -> "NAVER_OAUTH";
                case "kakao" -> "KAKAO_OAUTH";
                default -> throw new IllegalStateException();
            };
            String client = environment.getProperty(prefix + "_CLIENT_ID", "").strip();
            String secret = environment.getProperty(prefix + "_CLIENT_SECRET", "").strip();
            if (client.isEmpty() && secret.isEmpty()) continue;
            if (client.isEmpty() || secret.isEmpty() || configuredBase.isEmpty()) {
                throw new IllegalStateException("Incomplete OAuth configuration for " + provider);
            }
            active.put(provider, registration(provider)
                .clientId(client).clientSecret(secret)
                .redirectUri(validateOrigin(configuredBase) + callbackPath(provider)).build());
        }
        this.registrations = Map.copyOf(active);
        this.baseUrl = active.isEmpty() ? "" : validateOrigin(configuredBase);
    }

    SocialProviders(Map<String, ClientRegistration> registrations, String baseUrl) {
        this.registrations = Map.copyOf(registrations);
        this.baseUrl = baseUrl;
    }

    private static ClientRegistration.Builder registration(String provider) {
        if ("google".equals(provider)) {
            return CommonOAuth2Provider.GOOGLE.getBuilder(provider)
                .scope("openid", "profile").issuerUri("https://accounts.google.com");
        }
        var client = ClientRegistration.withRegistrationId(provider)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST);
        if ("naver".equals(provider)) {
            return client.clientName("Naver").scope("openid", "profile")
                .issuerUri("https://nid.naver.com").authorizationUri("https://nid.naver.com/oauth2/authorize")
                .tokenUri("https://nid.naver.com/oauth2/token").jwkSetUri("https://nid.naver.com/oauth2/jwks")
                .userInfoUri("https://openapi.naver.com/v1/nid/me").userNameAttributeName("sub");
        }
        return client.clientName("Kakao").scope("openid")
            .issuerUri("https://kauth.kakao.com").authorizationUri("https://kauth.kakao.com/oauth/authorize")
            .tokenUri("https://kauth.kakao.com/oauth/token").jwkSetUri("https://kauth.kakao.com/.well-known/jwks.json")
            .userInfoUri("https://kapi.kakao.com/v1/oidc/userinfo").userNameAttributeName("sub");
    }

    private static String validateOrigin(String value) {
        URI uri = URI.create(value);
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || !uri.getRawPath().isEmpty()
                || !("https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && LOOPBACK.contains(uri.getHost())))) {
            throw new IllegalStateException("AUTH_OAUTH_BASE_URL must be an HTTPS origin or an HTTP loopback origin");
        }
        return uri.toString();
    }

    @Override
    public ClientRegistration findByRegistrationId(String provider) {
        return registrations.get(provider);
    }

    List<String> enabled() {
        return SUPPORTED.stream().filter(registrations::containsKey).toList();
    }

    String baseUrl() {
        return baseUrl;
    }

    static String callbackPath(String provider) {
        return AUTH + "/" + provider + "/callback";
    }
}
