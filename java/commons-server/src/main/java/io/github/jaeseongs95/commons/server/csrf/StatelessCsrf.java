// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.DefaultCsrfToken;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The CSRF protection of a chain that keeps no session. Spring Security's CSRF filter stays on with its rule of the methods it checks, and no token is kept: no session is made and no cookie is set.
 * What a request must present is decided per request. Both values of a {@link Csrf} belong to the same chain:
 * {@code csrf.csrfTokenRepository(value.repository()).csrfTokenRequestHandler(value.handler())}.
 */
public final class StatelessCsrf {
    /**
     * What the CSRF configuration of a chain takes.
     *
     * @param repository the token repository
     * @param handler the request handler
     */
    public record Csrf(CsrfTokenRepository repository, CsrfTokenRequestHandler handler) {
        /**
         * Checks the values.
         *
         * @throws NullPointerException when one is null
         */
        public Csrf {
            Objects.requireNonNull(repository, "repository");
            Objects.requireNonNull(handler, "handler");
        }
    }

    private static final String HEADER_NAME = "X-CSRF-TOKEN";
    private static final String PARAMETER_NAME = "_csrf";

    private StatelessCsrf() {
    }

    /**
     * For a chain that takes nothing a browser attaches by itself: a request passes the filter when its origin is allowed, and is refused otherwise. Nothing is read from a header of the token, the
     * body or a parameter.
     *
     * <p>Do not use it where a bearer token is what lets a request skip the CSRF check: a request of an allowed origin without that token would pass the filter. Such a chain takes
     * {@link #unstored()} and keeps the default handler.
     *
     * @param allowedOrigin whether the origin of a request is allowed, such as {@link AllowedOrigins#allows}
     * @return the repository and the handler
     * @throws NullPointerException when {@code allowedOrigin} is null
     */
    public static Csrf originBound(Predicate<HttpServletRequest> allowedOrigin) {
        Objects.requireNonNull(allowedOrigin, "allowedOrigin");
        return new Csrf(unstored(), new CsrfTokenRequestAttributeHandler() {
            @Override
            public @Nullable String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
                return allowedOrigin.test(request) ? csrfToken.getToken() : null;
            }
        });
    }

    /**
     * A repository that keeps no token: each request meets a new random one. The default repository of Spring Security would make an HTTP session for every request the filter checks.
     *
     * @return the repository
     */
    public static CsrfTokenRepository unstored() {
        return new Unstored(HEADER_NAME, _ -> null);
    }

    /**
     * For a chain whose requests carry a signed ticket in a header of their own: that ticket is the CSRF token. A request passes when it has the header exactly once with a valid value. The token
     * is read from the header only, never from a parameter, because reading a parameter of a multipart request parses the body, which the check precedes. A page of another origin cannot add such
     * a header without a CORS preflight.
     *
     * @param header the name of the header of the ticket
     * @param valid whether a value is a valid ticket
     * @return the repository and the handler
     * @throws IllegalArgumentException when {@code header} is blank
     * @throws NullPointerException when an argument is null
     */
    public static Csrf headerTicket(String header, Predicate<String> valid) {
        if (header.isBlank()) {
            throw new IllegalArgumentException("header must not be blank.");
        }
        Objects.requireNonNull(valid, "valid");
        CsrfTokenRepository repository = new Unstored(header, request -> {
            List<String> values = Collections.list(request.getHeaders(header));
            return values.size() == 1 && !values.getFirst().isEmpty() && valid.test(values.getFirst()) ? values.getFirst() : null;
        });
        return new Csrf(repository, new CsrfTokenRequestAttributeHandler() {
            @Override
            public @Nullable String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
                return request.getHeader(csrfToken.getHeaderName());
            }
        });
    }

    /** Keeps nothing: the expected token is what {@code expected} finds in the request, else a random one that nothing can send. */
    private record Unstored(String header, Expected expected) implements CsrfTokenRepository {
        @Override
        public CsrfToken generateToken(HttpServletRequest request) {
            return new DefaultCsrfToken(header, PARAMETER_NAME, UUID.randomUUID().toString());
        }

        @Override
        public void saveToken(@Nullable CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
            // Nothing is kept between requests.
        }

        @Override
        public @Nullable CsrfToken loadToken(HttpServletRequest request) {
            String value = expected.in(request);
            return value == null ? null : new DefaultCsrfToken(header, PARAMETER_NAME, value);
        }
    }

    @FunctionalInterface
    private interface Expected {
        @Nullable String in(HttpServletRequest request);
    }
}
