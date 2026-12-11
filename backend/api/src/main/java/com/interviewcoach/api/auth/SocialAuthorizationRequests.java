package com.interviewcoach.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

final class SocialAuthorizationRequests implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    private static final String SESSION_KEY = SocialAuthorizationRequests.class.getName();
    static final String NEXT = SESSION_KEY + ".next";
    static final int TIMEOUT_SECONDS = 300;

    private record Pending(OAuth2AuthorizationRequest authorization, Instant expiresAt) {}

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute(SESSION_KEY) instanceof Pending pending)) return null;
        var authorization = pending.authorization();
        return pending.expiresAt().isAfter(Instant.now())
            && authorization.getState().equals(request.getParameter("state"))
            && authorization.getRedirectUri().equals(request.getRequestURL().toString())
            ? authorization : null;
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorization, HttpServletRequest request,
            HttpServletResponse response) {
        if (authorization == null) {
            removeAuthorizationRequest(request, response);
            return;
        }
        var session = request.getSession();
        session.setMaxInactiveInterval(TIMEOUT_SECONDS);
        session.setAttribute(SESSION_KEY, new Pending(authorization, Instant.now().plusSeconds(TIMEOUT_SECONDS)));
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
        var session = request.getSession(false);
        if (session == null) return null;
        synchronized (session) {
            var authorization = loadAuthorizationRequest(request);
            if (authorization != null) {
                session.removeAttribute(SESSION_KEY);
                request.setAttribute(NEXT, authorization.getAttribute(NEXT));
            }
            return authorization;
        }
    }
}
