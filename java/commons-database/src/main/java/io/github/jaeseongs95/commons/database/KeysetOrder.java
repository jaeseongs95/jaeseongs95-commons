// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * The order of a keyset list by a time column and, for rows of the same time, by an id column, each ascending or descending. It writes the end of a page statement: the
 * condition that starts the page next to a row ({@link KeysetSeek}) and the {@code ORDER BY}. The row limit follows it ({@link ConnectedDialect#applyLimit}).
 *
 * <p>The condition names the parameters {@code :dateAfter} (the time of the row of the place, bound as the column stores it; not named for a row without a time) and
 * {@code :dateAfterId} (its id), whatever the direction of the page.
 *
 * <p>Where the time column takes NULL ({@code nullableTime}), the rows without a time are the last of the list, by id, whatever the database's own place for NULL. Where it
 * does not, the statement has no term for NULL, so an index on both columns serves it.
 *
 * @param timeColumn the time column, with or without its table or alias
 * @param idColumn the id column, unique among the rows of the list, with or without its table or alias
 * @param ascending whether the oldest row comes first
 * @param nullableTime whether the time column takes NULL
 * @param idAscending whether, of rows with the same time or without one, the one with the smallest id comes first
 */
public record KeysetOrder(@Untainted String timeColumn, @Untainted String idColumn, boolean ascending, boolean nullableTime, boolean idAscending) {
    /** Refuses a name that is no column name. */
    public KeysetOrder {
        Statements.requireQualifiedColumn(timeColumn);
        Statements.requireQualifiedColumn(idColumn);
    }

    /**
     * The order of a list whose ids go in the direction of its times.
     *
     * @param timeColumn the time column
     * @param idColumn the id column
     * @param ascending whether the oldest row comes first, and of equal times the smallest id
     * @param nullableTime whether the time column takes NULL
     */
    public KeysetOrder(@Untainted String timeColumn, @Untainted String idColumn, boolean ascending, boolean nullableTime) {
        this(timeColumn, idColumn, ascending, nullableTime, ascending);
    }

    /**
     * The order of a list whose time column takes no NULL.
     *
     * @param timeColumn the time column
     * @param idColumn the id column
     * @param ascending whether the oldest row comes first
     */
    public KeysetOrder(@Untainted String timeColumn, @Untainted String idColumn, boolean ascending) {
        this(timeColumn, idColumn, ascending, false);
    }

    /**
     * The end of the statement of the first page: the {@code ORDER BY} of the list, with a leading space.
     *
     * @return the clause
     */
    public @Untainted String orderBy() {
        return orderBy(false);
    }

    /**
     * The end of the statement of a page that follows a row that has a time, with a leading space: {@link #page} of such a place.
     *
     * @return the condition and the {@code ORDER BY}
     */
    public @Untainted String after() {
        return condition(true, false) + orderBy(false);
    }

    /**
     * The end of a page statement, with a leading space. It follows the last condition of the statement's {@code WHERE} clause. A page before a row is read backwards
     * ({@link KeysetSeek#inListOrder}).
     *
     * @param seek the place of the page, or {@code null} for the first page
     * @return the condition of the place, if there is one, and the {@code ORDER BY}
     * @throws IllegalArgumentException if the place has no time and the time column takes no NULL
     */
    public @Untainted String page(@Nullable KeysetSeek seek) {
        if (seek == null) {
            return orderBy(false);
        }
        boolean timed = seek.at() != null;
        if (!timed && !nullableTime) {
            throw new IllegalArgumentException("A place without a time in an order whose time column " + timeColumn + " takes no NULL.");
        }
        boolean backwards = seek.direction() == KeysetSeek.Direction.BEFORE;
        return condition(timed, backwards) + orderBy(backwards);
    }

    /**
     * The conditions of a range of times on the time column, with a leading space each: at or after {@code :rangeFrom}, before {@code :rangeUntil}. The text depends on which
     * ends are given, never on their values.
     *
     * @param from whether the range has a beginning
     * @param until whether the range has an end
     * @return the conditions, empty without either end
     */
    public @Untainted String range(boolean from, boolean until) {
        @Untainted String begins = from ? " AND " + timeColumn + " >= :rangeFrom" : "";
        @Untainted String ends = until ? " AND " + timeColumn + " < :rangeUntil" : "";
        return begins + ends;
    }

    private @Untainted String orderBy(boolean backwards) {
        @Untainted String direction = ascending != backwards ? " ASC" : " DESC";
        @Untainted String idDirection = idAscending != backwards ? " ASC" : " DESC";
        @Untainted String sorted = timeColumn + direction + ", " + idColumn + idDirection;
        if (!nullableTime) {
            return " ORDER BY " + sorted;
        }
        @Untainted String nulls = backwards ? " DESC, " : " ASC, ";
        return " ORDER BY CASE WHEN " + timeColumn + " IS NULL THEN 1 ELSE 0 END" + nulls + sorted;
    }

    private @Untainted String condition(boolean timed, boolean backwards) {
        @Untainted String beyond = ascending != backwards ? " > " : " < ";
        @Untainted String from = ascending != backwards ? " >= " : " <= ";
        @Untainted String idBeyond = idAscending != backwards ? " > " : " < ";
        @Untainted String sameTime = "(" + timeColumn + " = :dateAfter AND " + idColumn + idBeyond + ":dateAfterId)";
        if (!timed) {
            // Among the rows without a time, which are the last of the list: after the place are those further on by id; before it, those and every row with a time.
            return backwards ? " AND (" + timeColumn + " IS NOT NULL OR " + idColumn + idBeyond + ":dateAfterId)"
                    : " AND " + timeColumn + " IS NULL AND " + idColumn + idBeyond + ":dateAfterId";
        }
        if (nullableTime && !backwards) {
            return " AND (" + timeColumn + " IS NULL OR " + timeColumn + beyond + ":dateAfter OR " + sameTime + ")";
        }
        // The plain bound before the OR form lets an index start at the place.
        return " AND " + timeColumn + from + ":dateAfter AND (" + timeColumn + beyond + ":dateAfter OR " + sameTime + ")";
    }
}
