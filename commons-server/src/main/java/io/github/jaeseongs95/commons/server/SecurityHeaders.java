// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** The names of the response headers that tell a browser what a page may do; Spring's {@code HttpHeaders} has none of them. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SecurityHeaders {
    public static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";
    public static final String REFERRER_POLICY = "Referrer-Policy";
    public static final String CROSS_ORIGIN_OPENER_POLICY = "Cross-Origin-Opener-Policy";
    public static final String CROSS_ORIGIN_RESOURCE_POLICY = "Cross-Origin-Resource-Policy";
}
