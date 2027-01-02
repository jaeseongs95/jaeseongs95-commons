// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/** Where a page starts in a list that is held whole, in order, and shown filtered: after the row that a cursor names. */
public final class Keysets {

    private Keysets() {
    }

    /**
     * The index, in the list of the rows that are shown, of the first row after the row with the key {@code after}. The place of that row is looked up in the whole ordered
     * list: a row that left the shown list after the page was read still has its place, so the rows after it are not lost.
     *
     * @param <T> the type of a row
     * @param ordered every row, in the order of the list
     * @param shown which rows the list shows
     * @param key the key of a row
     * @param after the key that the cursor names
     * @return how many shown rows stand up to and including that row, which is the index of the next one among the shown rows; {@code -1} when no row has the key, which is
     *     a damaged or foreign cursor and never the end of the list
     * @throws NullPointerException when an argument is {@code null}
     */
    public static <T> int startAfter(List<T> ordered, Predicate<? super T> shown, Function<? super T, String> key, String after) {
        Objects.requireNonNull(after, "after");
        int shownUpToRow = 0;
        for (T row : ordered) {
            if (shown.test(row)) {
                shownUpToRow++;
            }
            if (after.equals(key.apply(row))) {
                return shownUpToRow;
            }
        }
        return -1;
    }
}
