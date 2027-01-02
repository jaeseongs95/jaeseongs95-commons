// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * The coarse kind of an HTTP client, {@code <browser> / <operating system>}, read from its {@code User-Agent}: it stays the same across the updates of a browser and changes with another
 * browser, tool or system. The header is the client's own text, so the kind tells sessions apart and proves nothing.
 *
 * <p>An application may store the texts, so they are a contract. Browsers: {@code Edge}, {@code Opera}, {@code Firefox}, {@code Chrome}, {@code Safari}, {@code Java-HttpClient},
 * {@code Curl}, {@code Other}. Systems: {@code Windows}, {@code iOS}, {@code Android}, {@code macOS}, {@code Linux}, {@code Other}.
 */
public final class ClientKind {
    private ClientKind() {
    }

    /**
     * The kind of a client.
     *
     * @param userAgent the value of the {@code User-Agent} header, or null without one
     * @return the kind; {@code Other / Other} for a missing or blank header
     */
    public static String of(@Nullable String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "Other / Other";
        }
        String agent = userAgent.toLowerCase(Locale.ROOT);
        return browserOf(agent) + " / " + systemOf(agent);
    }

    // The order matters: Edge and Opera also name Chrome, and Chrome also names Safari.
    private static String browserOf(String agent) {
        if (agent.contains("edg/")) {
            return "Edge";
        }
        if (agent.contains("opr/") || agent.contains("opera")) {
            return "Opera";
        }
        if (agent.contains("firefox/") || agent.contains("fxios/")) {
            return "Firefox";
        }
        if (agent.contains("chrome/") || agent.contains("crios/")) {
            return "Chrome";
        }
        if (agent.contains("safari/") && !agent.contains("chrome")) {
            return "Safari";
        }
        if (agent.contains("java-http-client/")) {
            return "Java-HttpClient";
        }
        if (agent.contains("curl/")) {
            return "Curl";
        }
        return "Other";
    }

    // iOS before macOS: an iPhone names "like Mac OS X". Android before Linux: it names Linux.
    private static String systemOf(String agent) {
        if (agent.contains("windows")) {
            return "Windows";
        }
        if (agent.contains("iphone") || agent.contains("ipad") || agent.contains("ipod")) {
            return "iOS";
        }
        if (agent.contains("android")) {
            return "Android";
        }
        if (agent.contains("mac os x") || agent.contains("macintosh")) {
            return "macOS";
        }
        if (agent.contains("linux") || agent.contains("x11")) {
            return "Linux";
        }
        return "Other";
    }
}
