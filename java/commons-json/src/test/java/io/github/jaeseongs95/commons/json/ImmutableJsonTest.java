// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;

/** A tree of JSON is kept as it was when it was given: the caller's tree changes nothing of it, and neither does a reader. The containers of the JDK are tested with {@code FrozenValues} in commons-base. */
@VeridgerKind("UNIT")
class ImmutableJsonTest {
    private final JsonMapper mapper = new JsonMapper();

    private ObjectNode tree() {
        ObjectNode tree = mapper.createObjectNode().put("text", "hello").put("flag", true).put("count", 42).put("decimal", new BigDecimal("3.25")).putNull("nothing");
        tree.putArray("items").add("first").addNull().addObject().put("inner", 1);
        return tree.put("binary", "raw".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0521")
    void aTreeIsKeptAsItWasGiven() {
        ObjectNode tree = tree();
        Map<?, ?> kept = assertInstanceOf(Map.class, ImmutableJson.freeze(tree));

        tree.put("text", "changed").put("added", true);
        tree.withArray("items").add("changed");

        assertEquals(mapper.writeValueAsString(tree()), mapper.writeValueAsString(kept));
        assertEquals(new BigDecimal("3.25"), kept.get("decimal"));
        List<?> items = assertInstanceOf(List.class, kept.get("items"));
        assertThrows(UnsupportedOperationException.class, kept::clear);
        assertThrows(UnsupportedOperationException.class, items::clear);
        assertThrows(UnsupportedOperationException.class, assertInstanceOf(Map.class, items.getLast())::clear);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0522")
    void aTreeWithinAMapIsKeptAsWell() {
        ObjectNode tree = tree();
        Map<String, @Nullable Object> kept = ImmutableJson.freezeMap(Map.of("tree", tree));
        assertNotNull(kept);
        tree.put("text", "changed");

        assertEquals("hello", assertInstanceOf(Map.class, kept.get("tree")).get("text"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0523")
    void whatATreeCarriesOfTheProgramIsKeptAsWell() {
        Map<String, Object> carried = new HashMap<>(Map.of("k", "v"));
        Object kept = ImmutableJson.freeze(new POJONode(carried));
        carried.put("k", "changed");

        assertEquals(Map.of("k", "v"), kept);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0524")
    void theDeepFreezeKeepsOrderAndNullsAndDetachesFromMutables() {
        ObjectNode node = (ObjectNode) Json.MAPPER.readTree("{\"nested\":{\"k\":\"v\"},\"items\":[1,null]}");
        Object frozenValue = ImmutableJson.freeze(node);
        ((ObjectNode) node.get("nested")).put("k", "mutated");

        Map<?, ?> frozenRoot = assertInstanceOf(Map.class, frozenValue);
        Map<?, ?> frozenNested = assertInstanceOf(Map.class, frozenRoot.get("nested"));
        List<?> frozenItems = assertInstanceOf(List.class, frozenRoot.get("items"));
        assertEquals("v", frozenNested.get("k"));
        assertEquals(Arrays.asList(1, null), frozenItems);
        assertThrows(UnsupportedOperationException.class, frozenRoot::clear);
        assertThrows(UnsupportedOperationException.class, frozenNested::clear);
        assertThrows(UnsupportedOperationException.class, frozenItems::clear);

        List<@Nullable String> inner = new ArrayList<>(Arrays.asList("x", null));
        Map<String, @Nullable Object> source = new LinkedHashMap<>();
        source.put("second", null);
        source.put("first", inner);
        Map<String, @Nullable Object> frozenMap = ImmutableJson.freezeMap(source);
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
    @VeridgerCase("CF-TC-UNIT-0525")
    void noValueStaysNoValue() {
        assertNull(ImmutableJson.freeze(null));
        assertNull(ImmutableJson.freezeMap(null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0526")
    void aMissingValueIsNone() {
        assertNull(ImmutableJson.freeze(MissingNode.getInstance()));
    }

    /** {@code levels} arrays around an empty one, built without recursion. */
    private ArrayNode nested(int levels) {
        ArrayNode tree = mapper.createArrayNode();
        ArrayNode inner = tree;
        for (int i = 0; i < levels; i++) {
            inner = inner.addArray();
        }
        return tree;
    }

    // TODO-CASE a tree built deeper than the limit is refused as an argument and does not overflow the stack
    @Test
    void aTreeDeeperThanTheLimitIsRefused() {
        assertNotNull(ImmutableJson.freeze(nested(256)));
        assertThrows(IllegalArgumentException.class, () -> ImmutableJson.freeze(nested(257)));
        assertThrows(IllegalArgumentException.class, () -> ImmutableJson.freeze(nested(100_000)));
        assertThrows(IllegalArgumentException.class, () -> ImmutableJson.freezeMap(Map.of("tree", nested(100_000))));
    }
}
