// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The scope of a list query by {@link AllowList}. */
@VeridgerKind("SEC")
class AllowListTest {
    // TODO-CASE no allow-list lets everything through; an empty one, or a chosen owner outside it, lets nothing
    @Test
    void anEmptyListOrAnOwnerOutsideItExcludesEverything() {
        assertFalse(AllowList.<String>excludesAll(null, null));
        assertFalse(AllowList.excludesAll("p1", null));
        assertTrue(AllowList.excludesAll(null, Set.<String>of()));
        assertTrue(AllowList.excludesAll("p1", Set.of("p2")));
        assertFalse(AllowList.excludesAll("p1", Set.of("p1", "p2")));
        assertFalse(AllowList.excludesAll(null, Set.of("p1")));
    }

    // TODO-CASE only a query with no chosen owner and an allow-list spans the list chunk by chunk
    @Test
    void onlyAQueryWithoutAChosenOwnerSpansTheList() {
        assertTrue(AllowList.spansAllowed(null, Set.of("p1")));
        assertFalse(AllowList.spansAllowed("p1", Set.of("p1")));
        assertFalse(AllowList.<String>spansAllowed(null, null));
    }

    // TODO-CASE the ids of the allow-list come sorted and cut for the number of times one statement binds them, with none lost
    @Test
    void chunksAreSortedAndSized() {
        List<String> ids = IntStream.range(0, 1200).mapToObj(i -> "p" + (10_000 + i)).toList();
        Set<String> allowed = Set.copyOf(ids);

        List<List<String>> once = AllowList.chunks(allowed, Function.identity(), 1);
        List<List<String>> fiveTimes = AllowList.chunks(allowed, Function.identity(), 5);

        assertEquals(3, once.size());
        assertEquals(ids, once.stream().flatMap(List::stream).toList());
        assertEquals(3, fiveTimes.size());
        assertTrue(fiveTimes.stream().allMatch(chunk -> chunk.size() * 5 <= 2000));
        assertEquals(ids, fiveTimes.stream().flatMap(List::stream).toList());
        assertThrows(IllegalArgumentException.class, () -> AllowList.chunks(allowed, Function.identity(), 0));
    }
}
