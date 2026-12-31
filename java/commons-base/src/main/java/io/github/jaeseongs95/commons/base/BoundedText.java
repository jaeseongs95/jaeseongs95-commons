// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Objects;

/**
 * Truncates text to a maximum UTF-16 {@code char} length without splitting surrogate pairs, so bounded values remain valid text for storage columns,
 * logs and JSON documents.
 */
public final class BoundedText {
    private BoundedText() {
    }

    /**
     * Returns {@code text}, or its beginning when it is longer than {@code max} {@code char} units. A surrogate pair that would be split at the boundary is
     * dropped whole so the result never ends with an unpaired high surrogate.
     *
     * @param text the text to bound
     * @param max the maximum length in {@code char} units; must not be negative
     * @return the bounded prefix of {@code text}, or {@code ""} when {@code max} is {@code 0}
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when {@code max} is negative
     */
    public static String fitting(String text, int max) {
        if (fitsDirectly(text, max)) {
            return max == 0 ? "" : text;
        }
        boolean splits = Character.isHighSurrogate(text.charAt(max - 1)) && Character.isLowSurrogate(text.charAt(max));
        return text.substring(0, splits ? max - 1 : max);
    }

    /**
     * Returns {@code text}, or its end when it is longer than {@code max} {@code char} units. A surrogate pair that would be split at the boundary is
     * dropped whole so the result never starts with an unpaired low surrogate.
     *
     * @param text the text to bound
     * @param max the maximum length in {@code char} units; must not be negative
     * @return the bounded suffix of {@code text}, or {@code ""} when {@code max} is {@code 0}
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when {@code max} is negative
     */
    public static String ending(String text, int max) {
        if (fitsDirectly(text, max)) {
            return max == 0 ? "" : text;
        }
        int from = text.length() - max;
        boolean splits = Character.isLowSurrogate(text.charAt(from)) && Character.isHighSurrogate(text.charAt(from - 1));
        return text.substring(splits ? from + 1 : from);
    }

    private static boolean fitsDirectly(String text, int max) {
        Objects.requireNonNull(text, "text");
        if (max < 0) {
            throw new IllegalArgumentException("max must not be negative: " + max);
        }
        return max == 0 || text.length() <= max;
    }
}
