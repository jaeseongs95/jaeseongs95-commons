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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;

/** A tree of JSON is kept as it was when it was given: the caller's tree changes nothing of it, and neither does a reader. The containers of the JDK are tested with {@code FrozenValues} in commons-base. */
class ImmutableJsonTest {
    private final JsonMapper mapper = new JsonMapper();

    private ObjectNode tree() {
        ObjectNode tree = mapper.createObjectNode().put("text", "hello").put("flag", true).put("count", 42).put("decimal", new BigDecimal("3.25")).putNull("nothing");
        tree.putArray("items").add("first").addNull().addObject().put("inner", 1);
        return tree.put("binary", "raw".getBytes(StandardCharsets.UTF_8));
    }

    @Test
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
    void aTreeWithinAMapIsKeptAsWell() {
        ObjectNode tree = tree();
        Map<String, Object> kept = ImmutableJson.freezeMap(Map.of("tree", tree));
        assertNotNull(kept);
        tree.put("text", "changed");

        assertEquals("hello", assertInstanceOf(Map.class, kept.get("tree")).get("text"));
    }

    @Test
    void whatATreeCarriesOfTheProgramIsKeptAsWell() {
        Map<String, Object> carried = new HashMap<>(Map.of("k", "v"));
        Object kept = ImmutableJson.freeze(new POJONode(carried));
        carried.put("k", "changed");

        assertEquals(Map.of("k", "v"), kept);
    }

    @Test
    void aMissingValueIsNone() {
        assertNull(ImmutableJson.freeze(MissingNode.getInstance()));
    }
}
