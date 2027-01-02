// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Whether an address that a request sent leads to a page of the application that reads it, so that it may be followed with a redirect or a link: a path of this server.
 * An address of another host ({@code //host}) or with a scheme is none, and neither is one with a control character, a backslash (a browser reads it as a slash) or a
 * fragment.
 */
public final class LocalAddress {
    private LocalAddress() {
    }

    /**
     * Whether the text is an address of this application as it is.
     *
     * @param text the text
     * @param maxLength the most {@code char} units it may have
     * @return {@code true} if it starts with one slash, is no longer than {@code maxLength} and holds no control character, backslash or {@code #}
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when {@code maxLength} is less than 1
     */
    public static boolean isLocal(String text, int maxLength) {
        requirePositive(maxLength);
        return text.length() <= maxLength && text.startsWith("/") && !text.startsWith("//")
                && text.chars().noneMatch(c -> Character.isISOControl(c) || c == '\\' || c == '#');
    }

    /**
     * The address to go back to: the given one without the white space at its ends, when it is an address of this application, otherwise the fallback.
     *
     * @param raw the address that was sent, or {@code null}
     * @param fallback where to go instead
     * @param maxLength the most {@code char} units {@code raw} may have
     * @return the address or the fallback
     * @throws NullPointerException when {@code fallback} is {@code null}
     * @throws IllegalArgumentException when {@code maxLength} is less than 1
     */
    public static String safe(@Nullable String raw, String fallback, int maxLength) {
        Objects.requireNonNull(fallback, "fallback");
        requirePositive(maxLength);
        if (raw == null || raw.length() > maxLength) {
            return fallback;
        }
        String stripped = raw.strip();
        return isLocal(stripped, maxLength) ? stripped : fallback;
    }

    private static void requirePositive(int maxLength) {
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive: " + maxLength);
        }
    }
}
