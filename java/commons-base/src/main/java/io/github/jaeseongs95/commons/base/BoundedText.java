// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Truncates text to a maximum UTF-16 {@code char} length, or parts it into pieces of at most that length, without splitting surrogate pairs, so the values remain valid text
 * for storage columns, logs and JSON documents.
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

    /**
     * The whole text in parts of at most {@code max} {@code char} units, which joined give the text again: for a text that a receiver takes in pieces. A part ends with a
     * line where it can, and a surrogate pair is never split.
     *
     * @param text the text
     * @param max the most {@code char} units of a part, at least 2 so that a pair fits
     * @return the parts, none for the empty text
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when {@code max} is less than 2
     */
    public static List<String> parts(String text, int max) {
        Objects.requireNonNull(text, "text");
        if (max < 2) {
            throw new IllegalArgumentException("max must be at least 2: " + max);
        }
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = endOfPart(text, start, max);
            parts.add(text.substring(start, end));
            start = end;
        }
        return List.copyOf(parts);
    }

    private static int endOfPart(String text, int start, int max) {
        if (text.length() - start <= max) {
            return text.length();
        }
        int most = start + max;
        int line = text.lastIndexOf('\n', most - 1);
        if (line >= start) {
            return line + 1;
        }
        boolean splits = Character.isHighSurrogate(text.charAt(most - 1)) && Character.isLowSurrogate(text.charAt(most));
        return splits ? most - 1 : most;
    }

    private static boolean fitsDirectly(String text, int max) {
        Objects.requireNonNull(text, "text");
        if (max < 0) {
            throw new IllegalArgumentException("max must not be negative: " + max);
        }
        return max == 0 || text.length() <= max;
    }
}
