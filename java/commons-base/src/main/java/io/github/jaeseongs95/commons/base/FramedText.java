// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Texts written one after the other with their lengths, so that a separator inside a text never moves the border between two of them: {@code ["a,b"]} and
 * {@code ["a", "b"]} are written differently. A text is {@code <length>:<text>;} and an absent one is {@code null;}; the length counts UTF-16 code units. A list is its
 * number of items, {@code :} and the items. The form is meant to be stored and digested, so it does not change.
 */
public final class FramedText {
    private static final String ABSENT = "null;";

    private FramedText() {
    }

    /**
     * Writes a list.
     *
     * @param items the items, each of which may be {@code null}
     * @return the text, {@code null} for a {@code null} list
     */
    public static @Nullable String encode(@Nullable List<? extends @Nullable String> items) {
        if (items == null) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        text.append(items.size()).append(':');
        for (String item : items) {
            append(text, item);
        }
        return text.toString();
    }

    /**
     * Appends one item as {@link #encode} writes it, for a digest of several fields.
     *
     * @param text where to append
     * @param item the item, {@code null} for an absent one
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static void append(StringBuilder text, @Nullable String item) {
        Objects.requireNonNull(text, "text");
        if (item == null) {
            text.append(ABSENT);
        } else {
            text.append(item.length()).append(':').append(item).append(';');
        }
    }

    /**
     * Reads a list that {@link #encode} wrote, without loss.
     *
     * @param encoded the text
     * @return the items, unchangeable, each of which may be {@code null}
     * @throws NullPointerException when {@code encoded} is {@code null}
     * @throws IllegalStateException when the text is damaged: it is a stored text that this class did not write; the message says what is wrong and quotes nothing of it
     */
    public static List<@Nullable String> decode(String encoded) {
        int colon = encoded.indexOf(':');
        if (colon <= 0) {
            throw malformed("missing item count");
        }
        int count = number(encoded, 0, colon, "item count");
        // not sized by the count, which a damaged text can put at any size
        List<@Nullable String> items = new ArrayList<>();
        int position = colon + 1;
        for (int item = 0; item < count; item++) {
            if (encoded.startsWith(ABSENT, position)) {
                items.add(null);
                position += ABSENT.length();
                continue;
            }
            int separator = encoded.indexOf(':', position);
            if (separator <= position) {
                throw malformed("missing item length");
            }
            int length = number(encoded, position, separator, "item length");
            int start = separator + 1;
            if (length > encoded.length() - start) {
                throw malformed("truncated item");
            }
            int end = start + length;
            if (end >= encoded.length() || encoded.charAt(end) != ';') {
                throw malformed("missing item terminator");
            }
            items.add(encoded.substring(start, end));
            position = end + 1;
        }
        if (position != encoded.length()) {
            throw malformed("trailing content");
        }
        return Collections.unmodifiableList(items);
    }

    private static int number(String text, int start, int end, String label) {
        for (int index = start; index < end; index++) {
            char digit = text.charAt(index);
            if (digit < '0' || digit > '9') {
                throw malformed("invalid " + label);
            }
        }
        try {
            return Integer.parseInt(text, start, end, 10);
        } catch (NumberFormatException overflow) {
            throw new IllegalStateException("Malformed encoded list: " + label + " out of range", overflow);
        }
    }

    private static IllegalStateException malformed(String what) {
        return new IllegalStateException("Malformed encoded list: " + what);
    }
}
