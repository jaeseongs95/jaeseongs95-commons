// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

/** The names of the response headers that tell a browser what a page may do; Spring's {@code HttpHeaders} has none of them. */
public final class SecurityHeaders {
    /** The {@code Content-Security-Policy} response header name. */
    public static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";
    /** The {@code Referrer-Policy} response header name. */
    public static final String REFERRER_POLICY = "Referrer-Policy";
    /** The {@code Cross-Origin-Opener-Policy} response header name. */
    public static final String CROSS_ORIGIN_OPENER_POLICY = "Cross-Origin-Opener-Policy";
    /** The {@code Cross-Origin-Resource-Policy} response header name. */
    public static final String CROSS_ORIGIN_RESOURCE_POLICY = "Cross-Origin-Resource-Policy";

    private SecurityHeaders() {
    }
}
