// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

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
    void jsonAndJsonMapDeepFreezeOrderNullsAndDetachFromMutables() {
        ObjectNode node = (ObjectNode) Json.MAPPER.readTree("{\"nested\":{\"k\":\"v\"},\"items\":[1,null]}");
        Object frozenValue = ImmutableValues.json(node);
        ((ObjectNode) node.get("nested")).put("k", "mutated");

        Map<?, ?> frozenRoot = assertInstanceOf(Map.class, frozenValue);
        Map<?, ?> frozenNested = assertInstanceOf(Map.class, frozenRoot.get("nested"));
        List<?> frozenItems = assertInstanceOf(List.class, frozenRoot.get("items"));
        assertEquals("v", frozenNested.get("k"));
        assertEquals(Arrays.asList(1, null), frozenItems);
        assertThrows(UnsupportedOperationException.class, frozenRoot::clear);
        assertThrows(UnsupportedOperationException.class, frozenNested::clear);
        assertThrows(UnsupportedOperationException.class, frozenItems::clear);

        List<String> inner = new ArrayList<>(Arrays.asList("x", null));
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("second", null);
        source.put("first", inner);
        Map<String, Object> frozenMap = ImmutableValues.jsonMap(source);
        source.put("first", "changed");
        inner.add("y");

        assertNotNull(frozenMap);
        assertEquals(List.of("second", "first"), List.copyOf(frozenMap.keySet()));
        assertNull(frozenMap.get("second"));
        List<?> frozenInner = assertInstanceOf(List.class, frozenMap.get("first"));
        assertEquals(Arrays.asList("x", null), frozenInner);
        assertThrows(UnsupportedOperationException.class, frozenMap::clear);
        assertThrows(UnsupportedOperationException.class, frozenInner::clear);
    }

    @Test
    void noValueStaysNoValue() {
        assertNull(ImmutableValues.list(null));
        assertNull(ImmutableValues.map(null));
        assertNull(ImmutableValues.json(null));
        assertNull(ImmutableValues.jsonMap(null));
    }
}
