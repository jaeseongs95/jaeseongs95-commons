// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import java.io.IOException;
import java.util.Objects;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The refusals of a chain whose callers authenticate with a bearer token. The CSRF filter answers a request without that token before any authentication runs: when nobody is signed in and the
 * request carries no cookie (a client that is no browser), the refusal is the bearer challenge of the entry point, as for any request without a token. A request with a cookie (which a browser
 * attaches by itself), one of an authenticated caller and every other refusal go to the other handler.
 */
public final class BearerFirstDeniedHandler implements AccessDeniedHandler {
    private final AuthenticationEntryPoint bearer;
    private final AccessDeniedHandler forbidden;

    /**
     * Creates the handler.
     *
     * @param bearer writes the challenge
     * @param forbidden answers every other refusal
     * @throws NullPointerException when an argument is null
     */
    public BearerFirstDeniedHandler(AuthenticationEntryPoint bearer, AccessDeniedHandler forbidden) {
        this.bearer = Objects.requireNonNull(bearer, "bearer");
        this.forbidden = Objects.requireNonNull(forbidden, "forbidden");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException denied) throws IOException, ServletException {
        Authentication caller = SecurityContextHolder.getContext().getAuthentication();
        boolean signedIn = caller != null && caller.isAuthenticated() && !(caller instanceof AnonymousAuthenticationToken);
        Cookie[] cookies = request.getCookies();
        if (denied instanceof CsrfException && !signedIn && (cookies == null || cookies.length == 0)) {
            bearer.commence(request, response, new InsufficientAuthenticationException("Bearer token required", denied));
            return;
        }
        forbidden.handle(request, response, denied);
    }
}
