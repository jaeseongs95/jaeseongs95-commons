// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.util.List;
import java.util.stream.IntStream;

/**
 * One of several parts of a walk, for runners that do not know of each other: the parts of a list together hold every entry of
 * it exactly once, and the same list gives the same parts.
 *
 * @param index the number of the part, from one
 * @param count the number of parts
 */
public record Part(int index, int count) {

    /**
     * Validates.
     *
     * @throws IllegalArgumentException when there is no such part
     */
    public Part {
        if (count < 1 || index < 1 || index > count) {
            throw new IllegalArgumentException("no part " + index + "/" + count);
        }
    }

    /**
     * Everything as one part.
     *
     * @return the part {@code 1/1}
     */
    public static Part whole() {
        return new Part(1, 1);
    }

    /**
     * The part that a text of the form {@code index/count} names.
     *
     * @param text the text, such as {@code 2/12}
     * @return the part
     * @throws IllegalArgumentException when the text names no part
     */
    public static Part parse(String text) {
        String[] numbers = text.split("/", -1);
        if (numbers.length != 2) {
            throw new IllegalArgumentException("not index/count: " + text);
        }
        return new Part(Integer.parseInt(numbers[0]), Integer.parseInt(numbers[1]));
    }

    /**
     * The entries of this part: the entry at the place of the part and every one {@code count} places further on.
     *
     * @param all the whole list
     * @param <T> the type of an entry
     * @return the entries of this part, in their order
     */
    public <T> List<T> of(List<T> all) {
        return IntStream.iterate(index - 1, i -> i < all.size(), i -> i + count).mapToObj(all::get).toList();
    }
}
