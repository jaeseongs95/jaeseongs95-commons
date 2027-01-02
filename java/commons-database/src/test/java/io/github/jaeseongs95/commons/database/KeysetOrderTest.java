// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The text of {@link KeysetOrder} and the values of {@link KeysetSeek}. */
@VeridgerKind("UNIT")
class KeysetOrderTest {
    private static final Instant AT = Instant.parse("2026-12-10T10:00:00Z");

    // TODO-CASE the first page is ordered by time and id in the direction of the list, and a page after a row starts with a plain bound on the time
    @Test
    void writesTheOrderAndThePageAfterARow() {
        KeysetOrder newest = new KeysetOrder("created_at", "id", false);
        assertEquals(" ORDER BY created_at DESC, id DESC", newest.orderBy());
        assertEquals(" ORDER BY created_at DESC, id DESC", newest.page(null));
        assertEquals(" AND created_at <= :dateAfter AND (created_at < :dateAfter OR (created_at = :dateAfter AND id < :dateAfterId)) ORDER BY created_at DESC, id DESC",
                newest.after());
        assertEquals(newest.after(), newest.page(KeysetSeek.after(AT, "a")));
        assertEquals(" AND t.created_at >= :dateAfter AND (t.created_at > :dateAfter OR (t.created_at = :dateAfter AND t.id > :dateAfterId))"
                + " ORDER BY t.created_at ASC, t.id ASC", new KeysetOrder("t.created_at", "t.id", true).after());
    }

    // TODO-CASE a page before a row reverses both the comparison and the order
    @Test
    void aPageBeforeARowReadsBackwards() {
        assertEquals(" AND created_at >= :dateAfter AND (created_at > :dateAfter OR (created_at = :dateAfter AND id > :dateAfterId)) ORDER BY created_at ASC, id ASC",
                new KeysetOrder("created_at", "id", false).page(KeysetSeek.before(AT, "a")));
        assertEquals(" AND created_at <= :dateAfter AND (created_at < :dateAfter OR (created_at = :dateAfter AND id < :dateAfterId)) ORDER BY created_at DESC, id DESC",
                new KeysetOrder("created_at", "id", true).page(KeysetSeek.before(AT, "a")));
    }

    // TODO-CASE rows without a time are last whatever the direction of the list, in both directions of a page
    @Test
    void aTimeColumnThatTakesNullPutsThoseRowsLast() {
        KeysetOrder order = new KeysetOrder("at", "id", false, true);
        assertEquals(" ORDER BY CASE WHEN at IS NULL THEN 1 ELSE 0 END ASC, at DESC, id DESC", order.orderBy());
        assertEquals(" AND (at IS NULL OR at < :dateAfter OR (at = :dateAfter AND id < :dateAfterId))" + order.orderBy(), order.page(KeysetSeek.after(AT, "a")));
        assertEquals(" AND at IS NULL AND id < :dateAfterId" + order.orderBy(), order.page(KeysetSeek.after(null, "a")));
        String backwards = " ORDER BY CASE WHEN at IS NULL THEN 1 ELSE 0 END DESC, at ASC, id ASC";
        assertEquals(" AND at >= :dateAfter AND (at > :dateAfter OR (at = :dateAfter AND id > :dateAfterId))" + backwards, order.page(KeysetSeek.before(AT, "a")));
        assertEquals(" AND (at IS NOT NULL OR id > :dateAfterId)" + backwards, order.page(KeysetSeek.before(null, "a")));
    }

    // TODO-CASE ids that go against the times compare and sort their own way on the first page, after a row and before it
    @Test
    void theIdsGoTheirOwnDirection() {
        KeysetOrder order = new KeysetOrder("created_at", "id", false, false, true);
        assertEquals(" ORDER BY created_at DESC, id ASC", order.page(null));
        assertEquals(" AND created_at <= :dateAfter AND (created_at < :dateAfter OR (created_at = :dateAfter AND id > :dateAfterId)) ORDER BY created_at DESC, id ASC",
                order.page(KeysetSeek.after(AT, "a")));
        assertEquals(" AND created_at >= :dateAfter AND (created_at > :dateAfter OR (created_at = :dateAfter AND id < :dateAfterId)) ORDER BY created_at ASC, id DESC",
                order.page(KeysetSeek.before(AT, "a")));
        assertEquals(" ORDER BY created_at ASC, id DESC", new KeysetOrder("created_at", "id", true, false, false).orderBy());
    }

    // TODO-CASE rows without a time are last and go by id in the direction of the ids, also where that is against the times
    @Test
    void rowsWithoutATimeFollowTheDirectionOfTheIds() {
        KeysetOrder order = new KeysetOrder("at", "id", false, true, true);
        assertEquals(" ORDER BY CASE WHEN at IS NULL THEN 1 ELSE 0 END ASC, at DESC, id ASC", order.orderBy());
        assertEquals(" AND (at IS NULL OR at < :dateAfter OR (at = :dateAfter AND id > :dateAfterId))" + order.orderBy(), order.page(KeysetSeek.after(AT, "a")));
        assertEquals(" AND at IS NULL AND id > :dateAfterId" + order.orderBy(), order.page(KeysetSeek.after(null, "a")));
        String backwards = " ORDER BY CASE WHEN at IS NULL THEN 1 ELSE 0 END DESC, at ASC, id DESC";
        assertEquals(" AND at >= :dateAfter AND (at > :dateAfter OR (at = :dateAfter AND id < :dateAfterId))" + backwards, order.page(KeysetSeek.before(AT, "a")));
        assertEquals(" AND (at IS NOT NULL OR id < :dateAfterId)" + backwards, order.page(KeysetSeek.before(null, "a")));
    }

    // TODO-CASE the text of a time range depends only on which ends are given
    @Test
    void writesTheRangeOfTimes() {
        KeysetOrder order = new KeysetOrder("created_at", "id", true);
        assertEquals("", order.range(false, false));
        assertEquals(" AND created_at >= :rangeFrom", order.range(true, false));
        assertEquals(" AND created_at < :rangeUntil", order.range(false, true));
        assertEquals(" AND created_at >= :rangeFrom AND created_at < :rangeUntil", order.range(true, true));
    }

    // TODO-CASE a place needs an id and a direction, a place without a time needs a column that takes NULL, and a name that is no column is refused
    @Test
    void refusesWhatCannotBeAPlaceOrAColumn() {
        assertThrows(NullPointerException.class, () -> KeysetSeek.after(AT, nothing()));
        assertThrows(NullPointerException.class, () -> new KeysetSeek(AT, "a", nothing()));
        KeysetOrder order = new KeysetOrder("created_at", "id", true);
        assertThrows(IllegalArgumentException.class, () -> order.page(KeysetSeek.after(null, "a")));
        assertThrows(IllegalArgumentException.class, () -> new KeysetOrder("created_at; DROP TABLE t", "id", true));
        assertThrows(IllegalArgumentException.class, () -> new KeysetOrder("created_at", "a.b.c", true));
    }

    // TODO-CASE the rows of a page before a row are turned back into the order of the list, those after it are kept
    @Test
    void theRowsOfAPageComeInTheOrderOfTheList() {
        assertEquals(List.of(1, 2, 3), KeysetSeek.after(AT, "a").inListOrder(List.of(1, 2, 3)));
        assertEquals(List.of(3, 2, 1), KeysetSeek.before(AT, "a").inListOrder(List.of(1, 2, 3)));
    }

    private static <T> T nothing() {
        return new AtomicReference<T>().get();
    }
}
