package com.interviewcoach.api.auth;

import com.interviewcoach.api.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

@RestController
class SocialAuth {
    private static final String COMPLETE = "/auth/complete";
    private static final String TEMP_COOKIE = "INTERVIEW_OAUTH";
    private static final Set<String> DESTINATIONS = Set.of("/home", "/history", "/account", "/practice/preparation");
    private final SocialProviders providers;
    private final EmailAuthService accounts;
    private final AccessTokens tokens;
    private final SocialAuthorizationRequests authorizationRequests = new SocialAuthorizationRequests();
    private final boolean secureCookie;

    SocialAuth(SocialProviders providers, EmailAuthService accounts, AccessTokens tokens,
            @Value("${AUTH_COOKIE_SECURE:true}") boolean secureCookie) {
        this.providers = providers;
        this.accounts = accounts;
        this.tokens = tokens;
        this.secureCookie = secureCookie;
    }

    record Providers(List<String> providers) {}
    record AccountChoice(String confirmation_id, String provider, String display_name) {}
    record AccountDecision(String confirmation_id, Boolean confirmed) {}
    record AccountDecisionResult(String location) {}

    @GetMapping(SocialProviders.AUTH + "/providers")
    ResponseEntity<ApiResponses.Success<Providers>> providers() {
        return ApiResponses.success(200, new Providers(tokens.enabled() ? providers.enabled() : List.of()));
    }

    @GetMapping({SocialProviders.AUTH + "/{provider}/login", SocialProviders.AUTH + "/{provider}/callback"})
    ResponseEntity<Void> inactive(@PathVariable String provider) {
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION,
            COMPLETE + (SocialProviders.SUPPORTED.contains(provider) ? "?error=unavailable" : "?error=unsupported"))
            .header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    void configure(HttpSecurity http) {
        if (!tokens.enabled() || providers.enabled().isEmpty()) return;
        var delegate = new DefaultOAuth2AuthorizationRequestResolver(providers, SocialProviders.AUTH);
        delegate.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        var endpoint = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.GET, SocialProviders.AUTH + "/{provider}/login");
        var resolver = new OAuth2AuthorizationRequestResolver() {
            @Override
            public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
                var match = endpoint.matcher(request);
                if (!match.isMatch()) return null;
                return resolve(request, match.getVariables().get("provider"));
            }

            @Override
            public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String provider) {
                if (providers.findByRegistrationId(provider) == null
                        || !request.getRequestURL().toString().equals(providers.baseUrl() + request.getRequestURI())) {
                    return null;
                }
                String next = request.getParameter("return_to");
                var authorization = OAuth2AuthorizationRequest.from(delegate.resolve(request, provider))
                    .attributes(attributes -> attributes.put(SocialAuthorizationRequests.NEXT,
                        next != null && DESTINATIONS.contains(next) ? next : "/home"));
                boolean reauthenticate = "true".equals(request.getParameter("reauthenticate"));
                if ("kakao".equals(provider)) {
                    authorization.authorizationRequestUri(uri -> uri
                        .replaceQueryParam("scope", "openid,profile_nickname")
                        .replaceQueryParam("prompt", reauthenticate ? "login" : "select_account")
                        .build());
                } else if ("naver".equals(provider) && reauthenticate) {
                    authorization.authorizationRequestUri(uri -> uri
                        .replaceQueryParam("auth_type", "reauthenticate")
                        .build());
                }
                return authorization.build();
            }
        };
        var naverUsers = new DefaultOAuth2UserService();
        naverUsers.setAttributesConverter(userRequest -> SocialAuth::naverProfile);
        var naverOidc = new OidcUserService();
        naverOidc.setOauth2UserService(naverUsers);
        naverOidc.setRetrieveUserInfo(request -> true);
        var oidc = new OidcUserService();
        http.oauth2Login(login -> login.clientRegistrationRepository(providers)
            .authorizedClientRepository(new LoginOnlyClients())
            .authorizationEndpoint(authorization -> authorization.authorizationRequestResolver(resolver)
                .authorizationRequestRepository(authorizationRequests))
            .redirectionEndpoint(callback -> callback.baseUri(SocialProviders.AUTH + "/*/callback"))
            .userInfoEndpoint(userInfo -> userInfo.oidcUserService(request ->
                "naver".equals(request.getClientRegistration().getRegistrationId())
                    ? naverOidc.loadUser(request) : oidc.loadUser(request)))
            .successHandler(this::signIn)
            .failureHandler((request, response, cause) -> {
                clearTemporarySession(request, response);
                boolean denied = cause instanceof OAuth2AuthenticationException oauth
                    && "access_denied".equals(oauth.getError().getErrorCode())
                    && !SocialProviders.callbackPath("naver").equals(request.getRequestURI());
                redirect(response, COMPLETE + (denied ? "?error=cancelled" : "?error=failed"));
            }));
    }

    static Map<String, Object> naverProfile(Map<String, Object> attributes) {
        if (!"00".equals(attributes.get("resultcode")) || !(attributes.get("response") instanceof Map<?, ?> data)
                || !(data.get("id") instanceof String id) || id.isBlank()) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response"));
        }
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("sub", id);
        if (data.get("nickname") instanceof String nickname) profile.put("nickname", nickname);
        if (data.get("name") instanceof String name) profile.put("name", name);
        return profile;
    }

    private void signIn(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        var oauth = (OAuth2AuthenticationToken) authentication;
        String provider = oauth.getAuthorizedClientRegistrationId();
        var profile = oauth.getPrincipal();
        String name = displayName(profile.getAttributes());
        String next = (String) request.getAttribute(SocialAuthorizationRequests.NEXT);
        if ("naver".equals(provider) || "kakao".equals(provider)) {
            boolean pending = authorizationRequests.offerConfirmation(request, provider, profile.getName(), name, next);
            redirect(response, COMPLETE + (pending ? "?confirm=1" : "?error=failed"));
            return;
        }
        clearTemporarySession(request, response);
        try {
            issueSession(request, response, provider, profile.getName(), name);
            redirect(response, completion(next));
        } catch (AuthFailure failure) {
            redirect(response, COMPLETE + "?error=failed");
        }
    }

    AccountChoice accountChoice(HttpServletRequest request) {
        var confirmation = authorizationRequests.confirmation(request);
        if (confirmation == null) throw confirmationExpired();
        return new AccountChoice(confirmation.id(), confirmation.provider(), confirmation.name());
    }

    AccountDecisionResult decide(HttpServletRequest request, HttpServletResponse response, AccountDecision decision) {
        if (decision.confirmation_id() == null || decision.confirmed() == null) {
            throw new AuthFailure(422, "INVALID_INPUT", "계정 확인 선택을 다시 확인해 주세요.");
        }
        var confirmation = authorizationRequests.consumeConfirmation(request, decision.confirmation_id());
        if (confirmation == null) throw confirmationExpired();
        if (!decision.confirmed()) {
            return new AccountDecisionResult(SocialProviders.AUTH + "/" + confirmation.provider()
                + "/login?reauthenticate=true&return_to=" + confirmation.next());
        }
        issueSession(request, response, confirmation.provider(), confirmation.subject(), confirmation.name());
        return new AccountDecisionResult(completion(confirmation.next()));
    }

    private static AuthFailure confirmationExpired() {
        return new AuthFailure(409, "SOCIAL_CONFIRMATION_EXPIRED", "계정 확인 시간이 만료되었습니다. 다시 로그인해 주세요.");
    }

    private void issueSession(HttpServletRequest request, HttpServletResponse response, String provider, String subject,
            String name) {
        var previous = WebUtils.getCookie(request, AuthController.REFRESH_COOKIE);
        String existing = previous == null ? null : previous.getValue();
        var grant = provision(provider.toUpperCase(Locale.ROOT), subject, name, existing);
        AuthController.writeRefreshCookie(response, grant.refresh(), Duration.between(Instant.now(), grant.expires()), secureCookie);
    }

    private static String completion(String next) {
        return COMPLETE + (next == null || "/home".equals(next) ? "" : "?next=" + next);
    }

    private EmailAuthService.Grant provision(String provider, String subject, String name, String previous) {
        try {
            return accounts.socialLogin(provider, subject, name, previous);
        } catch (DuplicateKeyException concurrentSignup) {
            // The first transaction rolled back its user. The retry can use the winning identity.
            return accounts.socialLogin(provider, subject, name, previous);
        }
    }

    private static String displayName(Map<String, Object> profile) {
        for (String field : List.of("nickname", "name")) {
            if (profile.get(field) instanceof String value) {
                String name = value.strip();
                if (!name.isBlank() && name.codePointCount(0, name.length()) <= 100) return name;
            }
        }
        return null;
    }

    private void clearTemporarySession(HttpServletRequest request, HttpServletResponse response) {
        if (!authorizationRequests.closeExchange(request)) return;
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(TEMP_COOKIE, "")
            .path(SocialProviders.AUTH).httpOnly(true).secure(secureCookie).sameSite("Lax")
            .maxAge(Duration.ZERO).build().toString());
    }

    private static void redirect(HttpServletResponse response, String location) throws IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.sendRedirect(location);
    }

    private static final class LoginOnlyClients implements OAuth2AuthorizedClientRepository {
        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String registration, Authentication principal,
                HttpServletRequest request) { return null; }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                HttpServletRequest request, HttpServletResponse response) {}

        @Override
        public void removeAuthorizedClient(String registration, Authentication principal,
                HttpServletRequest request, HttpServletResponse response) {}
    }
}
