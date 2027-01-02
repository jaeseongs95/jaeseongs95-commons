// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The CSRF tokens of an application with pages, kept by another repository (usually {@code HttpSessionCsrfTokenRepository}), with one difference: a new session is made to keep a token only for a
 * page the browser is shown (a {@code GET} answered with a status below 400), so that a form on it can be sent back. A refused request and an error page make no session for their token. With a
 * session, and to remove a token, every call goes to the other repository.
 */
public final class PageCsrfTokens implements CsrfTokenRepository {
    private final CsrfTokenRepository sessions;

    /**
     * Creates the repository.
     *
     * @param sessions keeps the tokens in the HTTP session
     * @throws NullPointerException when {@code sessions} is null
     */
    public PageCsrfTokens(CsrfTokenRepository sessions) {
        this.sessions = Objects.requireNonNull(sessions, "sessions");
    }

    @Override
    public CsrfToken generateToken(HttpServletRequest request) {
        return sessions.generateToken(request);
    }

    @Override
    public void saveToken(@Nullable CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        if (token == null || request.getSession(false) != null || HttpMethod.GET.matches(request.getMethod()) && response.getStatus() < HttpServletResponse.SC_BAD_REQUEST) {
            sessions.saveToken(token, request, response);
        }
    }

    @Override
    public @Nullable CsrfToken loadToken(HttpServletRequest request) {
        return sessions.loadToken(request);
    }
}
