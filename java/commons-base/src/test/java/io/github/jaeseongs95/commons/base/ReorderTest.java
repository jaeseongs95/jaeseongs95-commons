// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static io.github.jaeseongs95.commons.base.Reorder.Placement.after;
import static io.github.jaeseongs95.commons.base.Reorder.Placement.before;
import static io.github.jaeseongs95.commons.base.Reorder.Placement.first;
import static io.github.jaeseongs95.commons.base.Reorder.Placement.last;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which numbers change when one entry of an ordered list is moved. */
@VeridgerKind("UNIT")
class ReorderTest {
    private static final List<String> CURRENT = List.of("a", "b", "c", "d");
    private static final Map<String, Long> NUMBERS = Map.of("a", 1L, "b", 2L, "c", 3L, "d", 4L);

    // TODO-CASE a move before, after, to the first or to the last place returns only the numbers that change, in the new order
    @Test
    void onlyTheNumbersThatChangeAreReturned() {
        assertEquals(List.of(Map.entry("d", 2L), Map.entry("b", 3L), Map.entry("c", 4L)),
                List.copyOf(Reorder.changes(CURRENT, NUMBERS, "d", before("b")).entrySet()));
        assertEquals(Map.of("b", 1L, "c", 2L, "a", 3L), Reorder.changes(CURRENT, NUMBERS, "a", after("c")));
        assertEquals(Map.of("c", 1L, "a", 2L, "b", 3L), Reorder.changes(CURRENT, NUMBERS, "c", first()));
        assertEquals(Map.of("c", 2L, "d", 3L, "b", 4L), Reorder.changes(CURRENT, NUMBERS, "b", last()));
    }

    // TODO-CASE a move to the place an entry has changes nothing, and stored numbers with gaps or none are numbered again
    @Test
    void theEntriesAreNumberedFromOneAgain() {
        assertEquals(Map.of(), Reorder.changes(CURRENT, NUMBERS, "b", after("a")));
        assertEquals(Map.of(), Reorder.changes(CURRENT, NUMBERS, "d", last()));
        assertEquals(Map.of("b", 2L, "c", 3L), Reorder.changes(List.of("a", "b", "c"), Map.of("a", 1L, "b", 5L), "a", first()));
    }

    // TODO-CASE a move that names an entry outside the list, itself as the anchor or a key twice is refused
    @Test
    void aMoveThatNamesNoOtherEntryIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Reorder.changes(CURRENT, NUMBERS, "z", first()));
        assertThrows(IllegalArgumentException.class, () -> Reorder.changes(CURRENT, NUMBERS, "a", before("z")));
        assertThrows(IllegalArgumentException.class, () -> Reorder.changes(CURRENT, NUMBERS, "a", after("a")));
        assertThrows(IllegalArgumentException.class, () -> Reorder.changes(List.of("a", "a"), NUMBERS, "a", first()));
    }
}
