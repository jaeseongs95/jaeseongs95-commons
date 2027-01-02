// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A name with its values as one word of a command line writes them: {@code <name>=<value>[,<value>...]}. */
public final class NameValues {
    private NameValues() {
    }

    /**
     * What one word gives. Which names and values are right is the caller's.
     *
     * @param name the name, not empty
     * @param values the values in the order written; none for {@code <name>=}
     */
    public record Entry(String name, List<String> values) {
        /**
         * Copies the values.
         *
         * @param name the name
         * @param values the values
         */
        public Entry {
            Objects.requireNonNull(name, "name");
            values = List.copyOf(values);
        }
    }

    /**
     * Reads a word. The name ends at the first {@code =}, and a comma separates values. White space around the name and each value is stripped, and an empty value is
     * left out.
     *
     * @param text the word
     * @return the name and values, or empty when the word has no {@code =} or no name before it
     */
    public static Optional<Entry> parse(String text) {
        int at = text.indexOf('=');
        String name = at < 0 ? "" : text.substring(0, at).strip();
        if (name.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Entry(name, Arrays.stream(text.substring(at + 1).split(",")).map(String::strip).filter(value -> !value.isEmpty()).toList()));
    }
}
