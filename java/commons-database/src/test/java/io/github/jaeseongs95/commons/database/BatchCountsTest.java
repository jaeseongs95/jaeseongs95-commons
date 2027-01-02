// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What {@link BatchCounts#missed} makes of the counts of a batch. */
@VeridgerKind("UNIT")
class BatchCountsTest {
    // TODO-CASE a statement that changed no row or several rows is missed, and nothing is read again when every statement has a count
    @Test
    void countedMissesNeedNoSecondRead() {
        assertEquals(List.of("b", "c"), BatchCounts.missed(new int[] {1, 0, 2}, List.of("a", "b", "c"), _ -> fail("nothing to read again")));
    }

    // TODO-CASE only the items without a count are read again, and they follow the counted misses
    @Test
    void onlyItemsWithoutACountAreReadAgain() {
        List<String> asked = new ArrayList<>();

        List<String> missed = BatchCounts.missed(new int[] {Statement.SUCCESS_NO_INFO, 0, 1, Statement.SUCCESS_NO_INFO}, List.of("a", "b", "c", "d"), uncounted -> {
            asked.addAll(uncounted);
            return List.of("d");
        });

        assertEquals(List.of("a", "d"), asked);
        assertEquals(List.of("b", "d"), missed);
    }

    // TODO-CASE counts that do not match the items are refused
    @Test
    void refusesCountsThatDoNotMatchTheItems() {
        assertThrows(IllegalArgumentException.class, () -> BatchCounts.missed(new int[] {1}, List.of("a", "b"), items -> items));
    }
}
