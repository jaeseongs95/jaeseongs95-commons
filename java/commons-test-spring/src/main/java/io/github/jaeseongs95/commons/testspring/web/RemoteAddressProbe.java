// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.core.Ordered;

/**
 * Records the client address and the scheme that the application sees for each request whose path ends with a suffix: the remote address after the server has applied (or has not applied) a
 * forwarding header, which is what the application would write to a log. It is a filter of the test in front of the other filters, so nothing is added to the product to observe it. As a bean
 * of a Spring Boot application with an embedded server it is registered by itself, just behind the highest precedence.
 */
public final class RemoteAddressProbe implements Filter, Ordered {

    private record Seen(String address, boolean secure) {
    }

    private final String pathSuffix;
    private final List<Seen> seen = new CopyOnWriteArrayList<>();

    /**
     * A probe of the requests of one path.
     *
     * @param pathSuffix what the request URI of a recorded request ends with
     */
    public RemoteAddressProbe(String pathSuffix) {
        this.pathSuffix = Objects.requireNonNull(pathSuffix, "pathSuffix");
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        if (request instanceof HttpServletRequest http && http.getRequestURI().endsWith(pathSuffix)) {
            seen.add(new Seen(http.getRemoteAddr(), http.isSecure()));
        }
        chain.doFilter(request, response);
    }

    @Override
    public int getOrder() {
        // behind a filter that must be the very first, such as the one that applies the forwarding headers
        return HIGHEST_PRECEDENCE + 1;
    }

    /**
     * The addresses seen so far.
     *
     * @return in the order of the requests
     */
    public List<String> seen() {
        return seen.stream().map(Seen::address).toList();
    }

    /**
     * Whether the application took each of those requests as one over HTTPS.
     *
     * @return in the order of the requests
     */
    public List<Boolean> secure() {
        return seen.stream().map(Seen::secure).toList();
    }
}
