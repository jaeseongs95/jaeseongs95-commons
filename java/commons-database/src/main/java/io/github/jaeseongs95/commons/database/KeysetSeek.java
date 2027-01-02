// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * The place in a keyset list that a page starts next to: the sort time and the id of one row, and the side of that row the page is on. {@link KeysetOrder#page} writes the
 * statement of the page.
 *
 * <p>A page {@link Direction#AFTER} the row is read in the order of the list. A page {@link Direction#BEFORE} it is read in the reverse order, starting with the row next to
 * the place, and is turned back with {@link #inListOrder}. A caller that reads one row more than a page holds (to tell whether more follow) cuts that row off first: it is
 * the last one read in both directions.
 *
 * @param at the sort time of the row, or {@code null} for a row without one (only in an order whose time column takes NULL)
 * @param id the id of the row
 * @param direction the side of the row the page is on
 */
public record KeysetSeek(@Nullable Instant at, String id, Direction direction) {
    /** The side of a row a page is on. */
    public enum Direction {
        /** The rows that follow the row in the list. */
        AFTER,
        /** The rows that precede the row in the list. */
        BEFORE
    }

    /** Refuses a missing id or direction. */
    public KeysetSeek {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(direction, "direction");
    }

    /**
     * The place of the page that follows a row.
     *
     * @param at the sort time of the row, or {@code null}
     * @param id the id of the row
     * @return the place
     */
    public static KeysetSeek after(@Nullable Instant at, String id) {
        return new KeysetSeek(at, id, Direction.AFTER);
    }

    /**
     * The place of the page that precedes a row.
     *
     * @param at the sort time of the row, or {@code null}
     * @param id the id of the row
     * @return the place
     */
    public static KeysetSeek before(@Nullable Instant at, String id) {
        return new KeysetSeek(at, id, Direction.BEFORE);
    }

    /**
     * The rows of a page in the order of the list.
     *
     * @param <T> the type of a row
     * @param read the rows of the page as the statement gave them, without the row read ahead
     * @return the rows as they are for a page after the row, reversed for a page before it
     */
    public <T> List<T> inListOrder(List<T> read) {
        return direction == Direction.AFTER ? List.copyOf(read) : List.copyOf(read.reversed());
    }
}
