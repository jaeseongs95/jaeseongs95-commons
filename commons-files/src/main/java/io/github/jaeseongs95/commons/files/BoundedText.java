// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Text cut to a length: of the column that keeps it, or of the line that shows it. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class BoundedText {
    /**
     * The text, or its beginning when it is longer than {@code max}. The length is counted in {@code char}s, the largest count a database gives a text, and a character of two
     * {@code char}s is kept or dropped whole: half of one is no text that a database or a JSON document takes.
     */
    public static String fitting(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        boolean splits = Character.isHighSurrogate(text.charAt(max - 1)) && Character.isLowSurrogate(text.charAt(max));
        return text.substring(0, splits ? max - 1 : max);
    }

    /** The text, or its end when it is longer than {@code max}, counted and kept whole as {@link #fitting} does. */
    public static String ending(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        int from = text.length() - max;
        boolean splits = Character.isLowSurrogate(text.charAt(from)) && Character.isHighSurrogate(text.charAt(from - 1));
        return text.substring(splits ? from + 1 : from);
    }
}
