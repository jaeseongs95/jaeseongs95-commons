// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import java.util.StringJoiner;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.springframework.security.web.AuthenticationEntryPoint;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The bearer challenge of RFC 6750, section 3, without the {@code resource_metadata} parameter, for a server that publishes no protected resource metadata. Spring Security's
 * {@code BearerTokenAuthenticationEntryPoint} always names that parameter. The parameters are the error, its description, URI and scope of an {@link OAuth2AuthenticationException}; the status is
 * that of a {@link BearerTokenError}, otherwise 401. A parameter whose value holds a quote, a backslash or a character outside the printable ASCII (RFC 6750, section 3) is left out.
 *
 * <p>Needs {@code org.springframework.security:spring-security-oauth2-resource-server}, which this module does not bring.
 */
public final class PlainBearerEntryPoint implements AuthenticationEntryPoint {
    /** Creates the entry point. */
    public PlainBearerEntryPoint() {
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) {
        int status = HttpStatus.UNAUTHORIZED.value();
        StringJoiner challenge = new StringJoiner(", ", "Bearer ", "");
        challenge.setEmptyValue("Bearer");
        if (authException instanceof OAuth2AuthenticationException oauth) {
            OAuth2Error error = oauth.getError();
            add(challenge, "error", error.getErrorCode());
            add(challenge, "error_description", error.getDescription());
            add(challenge, "error_uri", error.getUri());
            if (error instanceof BearerTokenError bearer) {
                add(challenge, "scope", bearer.getScope());
                status = bearer.getHttpStatus().value();
            }
        }
        response.addHeader(HttpHeaders.WWW_AUTHENTICATE, challenge.toString());
        response.setStatus(status);
    }

    private static void add(StringJoiner challenge, String name, @Nullable String value) {
        if (value != null && !value.isBlank() && value.chars().allMatch(c -> c >= ' ' && c <= '~' && c != '"' && c != '\\')) {
            challenge.add(name + "=\"" + value + "\"");
        }
    }
}
