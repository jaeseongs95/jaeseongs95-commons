// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Allows a request that carries no {@code Origin} header, or exactly one that is on the list. A request with that header comes from a page of a browser, so the list is what keeps a page of another
 * site from reaching the server; a request without it is none of a browser page. Origins are compared without regard to case. An empty list allows only requests without an {@code Origin}.
 */
public final class AllowedOrigins implements AuthorizationManager<RequestAuthorizationContext> {
    private final Set<String> allowed;

    /**
     * Creates the rule.
     *
     * @param origins the allowed origins, each as a browser sends it ({@code scheme://host[:port]})
     * @throws NullPointerException when {@code origins} or one of them is null
     */
    public AllowedOrigins(Collection<String> origins) {
        this.allowed = origins.stream().map(origin -> Objects.requireNonNull(origin, "origin").toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public AuthorizationDecision authorize(Supplier<? extends @Nullable Authentication> authentication, RequestAuthorizationContext context) {
        return new AuthorizationDecision(allows(context.getRequest()));
    }

    /**
     * Whether the request passes the rule.
     *
     * @param request the request
     * @return {@code true} for no {@code Origin} header, or exactly one of the list
     */
    public boolean allows(HttpServletRequest request) {
        List<String> origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        return origins.isEmpty() || origins.size() == 1 && allowed.contains(origins.getFirst().toLowerCase(Locale.ROOT));
    }
}
