// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Collection;
import java.util.Map;
import java.util.SequencedCollection;
import java.util.SequencedMap;

import org.jspecify.annotations.Nullable;

/**
 * The fingerprint of some values, for values that have no version of their own: a page carries the fingerprint of what it showed, and the save makes it again from what is
 * stored and refuses when the two differ. Each value is written with its length and a list with its size, so an absent value differs from an empty text, and
 * {@code ["ab", "c"]} from {@code ["a", "bc"]}. The fingerprint of equal values is the same on every run, so it does not change between releases.
 */
public final class Fingerprints {

    private Fingerprints() {
    }

    /**
     * The fingerprint of the values in this order: the SHA-256 digest in lower-case hex of their written form ({@link Digests#sha256Hex(String)}). An absent value is
     * {@code -}, a list is {@code [}, its size, {@code :} and its items, and any other value is the length of its {@code toString}, {@code :} and that text.
     *
     * @param values the values, each of which may be {@code null}
     * @return the 64 hex characters
     * @throws NullPointerException when {@code values} is {@code null}
     * @throws IllegalArgumentException when a value, or an item of one, has no stable text: a collection or a map without an order of its own (a hash set, the values of
     *     a hash map), whose items would come in another order on another run, or an array, whose {@code toString} names the object and not what it holds
     */
    public static String of(@Nullable Object... values) {
        StringBuilder text = new StringBuilder();
        for (Object value : values) {
            append(text, value);
        }
        return Digests.sha256Hex(text.toString());
    }

    private static void append(StringBuilder text, @Nullable Object value) {
        switch (value) {
            case null -> text.append('-');
            case SequencedCollection<?> items -> {
                text.append('[').append(items.size()).append(':');
                items.forEach(item -> append(text, item));
            }
            case Collection<?> _ -> throw unstable(value);
            case Map<?, ?> _ when !(value instanceof SequencedMap<?, ?>) -> throw unstable(value);
            default -> {
                if (value.getClass().isArray()) {
                    throw unstable(value);
                }
                String written = value.toString();
                text.append(written.length()).append(':').append(written);
            }
        }
    }

    private static IllegalArgumentException unstable(Object value) {
        return new IllegalArgumentException("a fingerprint needs values whose text is the same on every run, not " + value.getClass().getName());
    }
}
