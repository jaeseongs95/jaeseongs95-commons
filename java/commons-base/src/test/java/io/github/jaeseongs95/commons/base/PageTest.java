// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** One page of a list, read forwards or backwards with one row more than it holds. */
@VeridgerKind("UNIT")
class PageTest {
    // TODO-CASE a page holds at most the limit, and the row read ahead only tells that more follow
    @Test
    void theRowReadAheadTellsThatMoreFollow() {
        Page<Integer> full = Page.fromLookahead(List.of(1, 2), 2, Object::toString);
        assertEquals(List.of(1, 2), full.items());
        assertFalse(full.truncated());
        assertNull(full.nextCursor());
        assertNull(full.previousCursor());

        Page<Integer> more = Page.fromLookahead(List.of(1, 2, 3), 2, Object::toString);
        assertEquals(List.of(1, 2), more.items());
        assertTrue(more.truncated());
        assertEquals("2", more.nextCursor());

        Page<Integer> none = Page.fromLookahead(List.<Integer>of(), 2, Object::toString);
        assertEquals(List.of(), none.items());
        assertFalse(none.truncated());
        assertThrows(IllegalArgumentException.class, () -> Page.fromLookahead(List.of(1), 0, Object::toString));
    }

    // TODO-CASE a page read backwards stands in list order and tells truly whether rows precede and follow it
    @Test
    void aPageReadBackwardsTellsBothSides() {
        // the rows before 7 of the list 1..9, as the statement gives them: nearest first, one more than a page holds
        Page<Integer> middle = Page.fromLookbehind(List.of(6, 5, 4), 2, row -> "b" + row, row -> "a" + row);
        assertEquals(List.of(5, 6), middle.items());
        assertTrue(middle.truncated());
        assertEquals("a6", middle.nextCursor());
        assertEquals("b5", middle.previousCursor());

        Page<Integer> first = Page.fromLookbehind(List.of(2, 1), 2, row -> "b" + row, row -> "a" + row);
        assertEquals(List.of(1, 2), first.items());
        assertTrue(first.truncated());
        assertEquals("a2", first.nextCursor());
        assertNull(first.previousCursor());

        Page<Integer> none = Page.fromLookbehind(List.<Integer>of(), 2, row -> "b" + row, row -> "a" + row);
        assertEquals(List.of(), none.items());
        assertFalse(none.truncated());
        assertNull(none.nextCursor());
        assertNull(none.previousCursor());
        assertThrows(IllegalArgumentException.class, () -> Page.fromLookbehind(List.of(1), 0, Object::toString, Object::toString));
    }

    // TODO-CASE a page read after a place leads back from its first item
    @Test
    void aPageAfterAPlaceLeadsBack() {
        Page<Integer> page = Page.fromLookahead(List.of(3, 4, 5), 2, row -> "a" + row).precededBy(row -> "b" + row).withMatchingCount(9);
        assertEquals("b3", page.previousCursor());
        assertEquals("a4", page.nextCursor());
        assertEquals(9L, page.matchingCount());
        assertNull(Page.fromLookahead(List.<Integer>of(), 2, Object::toString).precededBy(Object::toString).previousCursor());
    }

    // TODO-CASE all pages of a list are read by following the next cursor while a page is truncated
    @Test
    void allPagesAreRead() {
        List<Integer> rows = IntStream.range(0, 7).boxed().toList();

        assertEquals(rows, Page.all(cursor -> {
            int from = cursor == null ? 0 : Integer.parseInt(cursor) + 1;
            return Page.fromLookahead(rows.subList(from, Math.min(rows.size(), from + 4)), 3, Object::toString);
        }));
        assertThrows(IllegalStateException.class, () -> Page.all(cursor -> Page.of(List.of(1), true, null)));
    }

    // TODO-CASE a page keeps its own copy of the items
    @Test
    void theItemsAreCopied() {
        List<Integer> items = new ArrayList<>(List.of(1));
        Page<Integer> page = Page.of(items, false, null);
        items.add(2);

        assertEquals(List.of(1), page.items());
        assertThrows(UnsupportedOperationException.class, () -> page.items().add(3));
    }
}
