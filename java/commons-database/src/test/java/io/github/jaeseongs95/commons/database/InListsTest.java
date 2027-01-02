// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

/** The chunked reads of {@link InLists}. */
class InListsTest {
    private static final InLists LISTS = InLists.DEFAULT;

    private static List<String> ids(int count) {
        return IntStream.range(0, count).mapToObj(i -> String.format("id-%04d", i)).toList();
    }

    // TODO-CASE one query per chunk of distinct values, every row once in the order of the chunks, and no query without values
    @Test
    void readQueriesOncePerChunk() {
        List<String> values = new ArrayList<>(ids(1001));
        values.add("id-0000");
        List<Integer> sizes = new ArrayList<>();

        List<String> rows = LISTS.read(values, chunk -> {
            sizes.add(chunk.size());
            return chunk.stream().map(id -> "row-" + id).toList();
        });

        assertEquals(List.of(500, 500, 1), sizes);
        assertEquals(ids(1001).stream().map(id -> "row-" + id).toList(), rows);
        assertEquals(List.of(), LISTS.read(List.<String>of(), _ -> List.of("never")));
        assertEquals(List.of(), LISTS.chunks(null));
    }

    // TODO-CASE a list named several times in a statement is cut so that its parameters stay within the most of a statement
    @Test
    void chunksShrinkWithTheOccurrencesOfTheList() {
        List<List<String>> fiveTimes = LISTS.chunks(ids(1200), 5);

        assertEquals(3, fiveTimes.size());
        assertTrue(fiveTimes.stream().allMatch(chunk -> chunk.size() * 5 <= 2000));
        assertEquals(ids(1200), fiveTimes.stream().flatMap(List::stream).toList());
        assertEquals(List.of(List.of("id-0000"), List.of("id-0001")), new InLists(3, 2).chunks(ids(2), 5));
        assertThrows(IllegalArgumentException.class, () -> LISTS.chunks(ids(1), 0));
        assertThrows(IllegalArgumentException.class, () -> new InLists(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new InLists(1, 0));
    }

    // TODO-CASE one chunk is returned as its query gave it; several are merged, sorted and cut to the limit
    @Test
    void firstRowsMergesSortsAndCuts() {
        List<List<Integer>> one = List.of(List.of(3, 1, 2));
        assertEquals(List.of(3, 1, 2), LISTS.firstRows(one, chunk -> chunk, Comparator.<Integer>naturalOrder(), 2));

        List<List<Integer>> three = List.of(List.of(9, 4), List.of(7, 1), List.of(8, 2));
        assertEquals(List.of(1, 2, 4, 7), LISTS.firstRows(three, chunk -> chunk, Comparator.<Integer>naturalOrder(), 4));
        assertEquals(List.of(9, 8, 7, 4, 2, 1), LISTS.firstRows(three, chunk -> chunk, Comparator.<Integer>reverseOrder(), 10));
    }

    private record Row(String key, int rank) {
    }

    // TODO-CASE firstRows with a key keeps the first row of each key across chunks before sorting and cutting
    @Test
    void firstRowsWithAKeyDropsRepeats() {
        List<List<Row>> chunks = List.of(List.of(new Row("a", 2), new Row("b", 5)), List.of(new Row("a", 9), new Row("c", 1)));

        assertEquals(List.of(new Row("c", 1), new Row("a", 2), new Row("b", 5)),
                LISTS.firstRows(chunks, chunk -> chunk, Row::key, Comparator.comparingInt(Row::rank), 10));
    }

    // TODO-CASE sum adds the count of every chunk
    @Test
    void sumAddsEveryChunk() {
        assertEquals(30L, LISTS.sum(List.of(List.of(1, 2), List.of(3)), chunk -> chunk.size() * 10L));
        assertEquals(0L, LISTS.sum(List.<List<Integer>>of(), _ -> 1L));
    }
}
