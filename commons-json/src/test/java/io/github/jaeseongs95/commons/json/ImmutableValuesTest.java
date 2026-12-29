// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** A snapshot of a list or a map keeps its order and its null values, and does not change with the original. */
class ImmutableValuesTest {
    @Test
    void aListAndAMapAreSnapshots() {
        List<String> list = new ArrayList<>(Arrays.asList("b", null, "a"));
        Map<String, String> map = new LinkedHashMap<>();
        map.put("second", null);
        map.put("first", "value");
        List<String> keptList = ImmutableValues.list(list);
        Map<String, String> keptMap = ImmutableValues.map(map);
        list.add("changed");
        map.put("first", "changed");

        assertEquals(Arrays.asList("b", null, "a"), keptList);
        assertEquals(List.of("second", "first"), List.copyOf(keptMap.keySet()));
        assertEquals("value", keptMap.get("first"));
        assertThrows(UnsupportedOperationException.class, keptList::clear);
        assertThrows(UnsupportedOperationException.class, keptMap::clear);
    }

    @Test
    void noValueStaysNoValue() {
        assertNull(ImmutableValues.list(null));
        assertNull(ImmutableValues.map(null));
    }
}
