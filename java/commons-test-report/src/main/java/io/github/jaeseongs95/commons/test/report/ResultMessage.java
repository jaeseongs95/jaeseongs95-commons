// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;

/**
 * The message of a test result as it is stored. A message is the output of a test and not something a person wrote, so it is made storable and kept whole, never cut and
 * never refused.
 */
public final class ResultMessage {

    private static final int REPLACEMENT = 0xFFFD;

    private ResultMessage() {
    }

    /**
     * The message made storable, masked and with its edges stripped, whole. A character that cannot be stored in a text, a NUL or half of a surrogate pair that stands
     * alone, becomes U+FFFD before the mask sees it.
     *
     * @param raw the message, or {@code null}
     * @param mask replaces what the caller does not store; it returns the text unchanged when there is nothing of that
     * @return the message, or {@code null} when {@code raw} is {@code null} or nothing but white space is left
     */
    public static @Nullable String of(@Nullable String raw, UnaryOperator<String> mask) {
        if (raw == null) {
            return null;
        }
        StringBuilder storable = new StringBuilder(raw.length());
        raw.codePoints().map(cp -> unstorable(cp) ? REPLACEMENT : cp).forEach(storable::appendCodePoint);
        String masked = mask.apply(storable.toString());
        return masked.isBlank() ? null : masked.strip();
    }

    private static boolean unstorable(int cp) {
        return cp == 0 || cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE;
    }
}
