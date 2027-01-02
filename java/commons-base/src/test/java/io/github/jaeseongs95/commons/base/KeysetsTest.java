// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static io.github.jaeseongs95.commons.base.Nulls.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Where the next page starts in a list that is held whole and shown filtered. */
@VeridgerKind("UNIT")
class KeysetsTest {
    private static final List<String> ORDERED = List.of("a", "b", "c", "d");

    // TODO-CASE the next page starts after the row of the cursor, counted among the shown rows, also when that row is no longer shown
    @Test
    void theRowsAfterARowThatLeftTheListAreNotLost() {
        assertEquals(2, Keysets.startAfter(ORDERED, _ -> true, Function.identity(), "b"));
        assertEquals(1, Keysets.startAfter(ORDERED, row -> !row.equals("b"), Function.identity(), "b"));
        assertEquals(0, Keysets.startAfter(ORDERED, row -> row.equals("d"), Function.identity(), "b"));
        assertEquals(4, Keysets.startAfter(ORDERED, _ -> true, Function.identity(), "d"));
    }

    // TODO-CASE a key that no row has is told apart from the end of the list
    @Test
    void aKeyThatNoRowHasIsNotTheEnd() {
        assertEquals(-1, Keysets.startAfter(ORDERED, _ -> true, Function.identity(), "z"));
        assertEquals(-1, Keysets.startAfter(List.of(), _ -> true, Function.identity(), "a"));
        assertThrows(NullPointerException.class, () -> Keysets.startAfter(ORDERED, _ -> true, Function.identity(), nullValue()));
    }
}
