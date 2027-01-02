// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * One page of a list that is read by keyset: the items in the order of the list, whether rows follow them and, when they do, the cursor of the next page, and the cursor of
 * the page before when rows precede them. A cursor is opaque, belongs to one list and the filters it was made with, and holds only a position; which side of the position a
 * cursor leads to is part of what the caller writes into it, or of the name it sends it under.
 *
 * @param <T> the type of an item
 * @param items the items, in the order of the list
 * @param truncated whether rows of the list follow the items
 * @param nextCursor the cursor of the page that follows, {@code null} when there is none
 * @param matchingCount how many rows of the whole list match, {@code null} when they were not counted
 * @param previousCursor the cursor of the page before, {@code null} when there is none
 */
public record Page<T>(List<T> items, boolean truncated, @Nullable String nextCursor, @Nullable Long matchingCount, @Nullable String previousCursor) {

    /** Keeps an unchangeable copy of the items. */
    public Page {
        items = List.copyOf(items);
    }

    /**
     * A page with neither a count nor a page before it.
     *
     * @param <T> the type of an item
     * @param items the items
     * @param truncated whether more follow
     * @param nextCursor the cursor of the next page, or {@code null}
     * @return the page
     */
    public static <T> Page<T> of(List<T> items, boolean truncated, @Nullable String nextCursor) {
        return new Page<>(items, truncated, nextCursor, null, null);
    }

    /**
     * The page of the rows of a statement that reads forwards, from the start of the list or from a place, one row more than a page holds: that row only tells that more
     * follow. The page has no cursor of a page before it; a page that was read after a place gets one with {@link #precededBy}.
     *
     * @param <T> the type of an item
     * @param rows the rows as the statement gave them, at most {@code limit + 1}
     * @param limit the most items of a page
     * @param cursorOfLast the cursor of the page that follows an item
     * @return the page
     * @throws IllegalArgumentException when {@code limit} is less than 1
     */
    public static <T> Page<T> fromLookahead(List<T> rows, int limit, Function<T, String> cursorOfLast) {
        requireLimit(limit);
        if (rows.size() <= limit) {
            return of(rows, false, null);
        }
        List<T> items = List.copyOf(rows.subList(0, limit));
        return of(items, true, cursorOfLast.apply(items.getLast()));
    }

    /**
     * The page before a place, of the rows of a statement that reads backwards from it, one row more than a page holds: the rows arrive in the reverse order of the list,
     * the one next to the place first, and that one more row only tells that rows precede the page. Rows follow the page (the row of the place and those after it), so a
     * page that holds an item is truncated. Without any row the page is empty and leads nowhere.
     *
     * @param <T> the type of an item
     * @param rows the rows as the statement gave them, at most {@code limit + 1}
     * @param limit the most items of a page
     * @param cursorOfFirst the cursor of the page that precedes an item
     * @param cursorOfLast the cursor of the page that follows an item
     * @return the page, its items in the order of the list
     * @throws IllegalArgumentException when {@code limit} is less than 1
     */
    public static <T> Page<T> fromLookbehind(List<T> rows, int limit, Function<T, String> cursorOfFirst, Function<T, String> cursorOfLast) {
        requireLimit(limit);
        if (rows.isEmpty()) {
            return of(rows, false, null);
        }
        List<T> items = List.copyOf(rows.subList(0, Math.min(limit, rows.size())).reversed());
        return new Page<>(items, true, cursorOfLast.apply(items.getLast()), null, rows.size() > limit ? cursorOfFirst.apply(items.getFirst()) : null);
    }

    /**
     * This page as one that has rows before it, for a page that was read after a place.
     *
     * @param cursorOfFirst the cursor of the page that precedes an item
     * @return the page with the cursor of the page before its first item; an empty page has no item to lead back from and stays as it is
     */
    public Page<T> precededBy(Function<T, String> cursorOfFirst) {
        return items.isEmpty() ? this : new Page<>(items, truncated, nextCursor, matchingCount, cursorOfFirst.apply(items.getFirst()));
    }

    /**
     * This page with the number of all matches.
     *
     * @param count the number
     * @return the page
     */
    public Page<T> withMatchingCount(long count) {
        return new Page<>(items, truncated, nextCursor, count, previousCursor);
    }

    /**
     * The items of every page of a list, read from the first page on while a page is truncated.
     *
     * @param <T> the type of an item
     * @param fetch gives the page of a cursor, and the first page for {@code null}
     * @return all items
     * @throws IllegalStateException when a truncated page names no next page
     */
    public static <T> List<T> all(Function<@Nullable String, Page<T>> fetch) {
        List<T> all = new ArrayList<>();
        Page<T> page = fetch.apply(null);
        all.addAll(page.items());
        while (page.truncated()) {
            String cursor = page.nextCursor();
            if (cursor == null) {
                throw new IllegalStateException("a truncated page names no next page");
            }
            page = fetch.apply(cursor);
            all.addAll(page.items());
        }
        return List.copyOf(all);
    }

    private static void requireLimit(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
    }
}
