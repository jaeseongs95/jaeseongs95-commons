// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Objects;

/**
 * A part of a public contract that is to go: it was marked deprecated in the release {@code since}, keeps working for the rest of that major version and is removed in the
 * next one ({@link #removedIn}); {@code replacement} says what to use instead. Which kinds of parts there are, and what form the name of each kind has, is the product's.
 *
 * @param <K> the type of the kinds
 * @param kind what kind of part it is
 * @param name its name as a user writes it
 * @param since the release that marked it
 * @param replacement what replaces it, as a user writes it
 */
public record Deprecation<K>(K kind, String name, StableVersion since, String replacement) {

    /**
     * Refuses an entry that names nothing.
     *
     * @throws NullPointerException when {@code kind}, {@code name}, {@code since} or {@code replacement} is {@code null}
     * @throws IllegalArgumentException when {@code name} or {@code replacement} shows nothing
     */
    public Deprecation {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(replacement, "replacement");
        if (!VisibleText.hasVisibleGlyph(name)) {
            throw new IllegalArgumentException("a deprecation names its part");
        }
        if (!VisibleText.hasVisibleGlyph(replacement)) {
            throw new IllegalArgumentException("a deprecation names its replacement");
        }
    }

    /**
     * The major version that removes the part: the one after the major version of {@link #since}.
     *
     * @return the major version
     */
    public int removedIn() {
        return since.major() + 1;
    }
}
