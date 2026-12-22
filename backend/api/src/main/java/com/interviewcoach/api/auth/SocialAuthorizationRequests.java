package com.interviewcoach.api.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

final class SocialAuthorizationRequests implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    private static final String SESSION_KEY = SocialAuthorizationRequests.class.getName();
    private static final String EXCHANGE = SESSION_KEY + ".exchange";
    static final String NEXT = SESSION_KEY + ".next";
    static final int TIMEOUT_SECONDS = 300;

    private record Pending(OAuth2AuthorizationRequest authorization, Instant expiresAt) {}

    record Confirmation(String id, String provider, String subject, String name, String next, Instant expiresAt) {}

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
        synchronized (session) {
            session.setMaxInactiveInterval(TIMEOUT_SECONDS);
            session.setAttribute(SESSION_KEY, new Pending(authorization, Instant.now().plusSeconds(TIMEOUT_SECONDS)));
        }
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
        var session = request.getSession(false);
        if (session == null) return null;
        synchronized (session) {
            var authorization = loadAuthorizationRequest(request);
            if (authorization != null) {
                var exchange = new Object();
                session.setAttribute(SESSION_KEY, exchange);
                request.setAttribute(EXCHANGE, exchange);
                request.setAttribute(NEXT, authorization.getAttribute(NEXT));
            }
            return authorization;
        }
    }

    boolean offerConfirmation(HttpServletRequest request, String provider, String subject, String name, String next) {
        var session = request.getSession(false);
        var exchange = request.getAttribute(EXCHANGE);
        if (session == null || exchange == null) return false;
        synchronized (session) {
            if (session.getAttribute(SESSION_KEY) != exchange) return false;
            session.setAttribute(SESSION_KEY, new Confirmation(UUID.randomUUID().toString(), provider, subject,
                name, next, Instant.now().plusSeconds(TIMEOUT_SECONDS)));
            return true;
        }
    }

    Confirmation confirmation(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null) return null;
        synchronized (session) {
            return activeConfirmation(session);
        }
    }

    Confirmation consumeConfirmation(HttpServletRequest request, String id) {
        var session = request.getSession(false);
        if (session == null) return null;
        synchronized (session) {
            var confirmation = activeConfirmation(session);
            if (confirmation == null || !confirmation.id().equals(id)) return null;
            session.removeAttribute(SESSION_KEY);
            return confirmation;
        }
    }

    private static Confirmation activeConfirmation(HttpSession session) {
        if (!(session.getAttribute(SESSION_KEY) instanceof Confirmation confirmation)) return null;
        if (confirmation.expiresAt().isAfter(Instant.now())) return confirmation;
        session.removeAttribute(SESSION_KEY);
        return null;
    }

    boolean closeExchange(HttpServletRequest request) {
        var session = request.getSession(false);
        var exchange = request.getAttribute(EXCHANGE);
        if (session == null || exchange == null) return false;
        synchronized (session) {
            if (session.getAttribute(SESSION_KEY) != exchange) return false;
            session.invalidate();
            return true;
        }
    }
}
