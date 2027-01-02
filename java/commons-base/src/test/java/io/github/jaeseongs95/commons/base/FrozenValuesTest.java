// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A frozen map does not change with the containers it was made from, and refuses a change by its reader. */
@VeridgerKind("UNIT")
class FrozenValuesTest {
    /** A container of the caller, what the caller does to it once it was frozen, and what the frozen copy still says. */
    static Stream<Arguments> containersOfTheCaller() {
        List<@Nullable Object> list = new ArrayList<>(Arrays.asList("a", null));
        Set<@Nullable Object> set = new LinkedHashSet<>(Arrays.asList("a", "b", null));
        Queue<Object> queue = new ArrayDeque<>(List.of("a"));
        Map<String, @Nullable Object> map = new LinkedHashMap<>();
        map.put("field", "summary");
        map.put("detail", null);
        @Nullable Object[] objects = {"a", null};
        int[] ints = {1, 2};
        long[] longs = {10L, 20L};
        byte[] bytes = {4, 5};
        boolean[] booleans = {true, false};
        return Stream.of(
                Arguments.of("list", list, (Runnable) () -> list.set(0, "changed"), Arrays.asList("a", null)),
                Arguments.of("set", set, (Runnable) () -> set.add("changed"), new LinkedHashSet<>(set)),
                Arguments.of("queue", queue, (Runnable) () -> queue.add("changed"), List.of("a")),
                Arguments.of("map", map, (Runnable) () -> map.put("field", "changed"), new LinkedHashMap<>(map)),
                Arguments.of("objects", objects, (Runnable) () -> objects[0] = "changed", Arrays.asList("a", null)),
                Arguments.of("ints", ints, (Runnable) () -> ints[0] = 99, List.of(1, 2)),
                Arguments.of("longs", longs, (Runnable) () -> longs[0] = 99L, List.of(10L, 20L)),
                Arguments.of("bytes", bytes, (Runnable) () -> bytes[0] = 99, List.of((byte) 4, (byte) 5)),
                Arguments.of("booleans", booleans, (Runnable) () -> booleans[0] = false, List.of(true, false)));
    }

    @ParameterizedTest(name = "{0}")
    @VeridgerCase("CF-TC-UNIT-0541")
    @MethodSource("containersOfTheCaller")
    void aFrozenMapDoesNotChangeWithTheContainersItWasMadeFrom(String kind, Object container, Runnable change, Object said) {
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("direct", container);
        given.put("nested", new ArrayList<>(List.of(container)));
        Map<String, @Nullable Object> read = FrozenValues.freezeMap(given);
        assertNotNull(read);
        change.run();
        given.put("injected", true);

        assertEquals(Map.of("direct", said, "nested", List.of(said)), read, kind);
        assertRefusesAnEntry(read);
        assertRefusesToBeCleared(Objects.requireNonNull(read.get("direct")));
        assertRefusesToBeCleared(assertInstanceOf(List.class, read.get("nested")).getFirst());
    }

    private static void assertRefusesToBeCleared(Object container) {
        assertThrows(UnsupportedOperationException.class, container instanceof Map<?, ?> map ? map::clear : assertInstanceOf(Collection.class, container)::clear);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0542")
    void theOrderOfTheEntriesAndANullValueAreKept() {
        Map<String, @Nullable Object> given = new LinkedHashMap<>();
        given.put("second", null);
        given.put("first", new LinkedHashSet<>(List.of("b", "a")));
        Map<String, @Nullable Object> read = FrozenValues.freezeMap(given);
        assertNotNull(read);
        assertEquals(List.of("second", "first"), List.copyOf(read.keySet()));
        assertNull(read.get("second"));
        assertArrayEquals(new Object[] {"b", "a"}, assertInstanceOf(Set.class, read.get("first")).toArray());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0543")
    void noMapStaysNoMap() {
        assertNull(FrozenValues.freezeMap(null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0544")
    void cyclicContainersAreRejectedWhileSharedDagReferencesAreAllowed() {
        List<Object> shared = new ArrayList<>(List.of("value"));
        Map<String, Object> dag = new LinkedHashMap<>();
        dag.put("left", shared);
        dag.put("right", shared);
        Map<String, @Nullable Object> frozenDag = FrozenValues.freezeMap(dag);
        assertNotNull(frozenDag);
        shared.add("mutated");
        assertEquals(List.of("value"), frozenDag.get("left"));
        assertEquals(List.of("value"), frozenDag.get("right"));

        Map<String, Object> cyclicMap = new LinkedHashMap<>();
        cyclicMap.put("inner", new LinkedHashMap<>(Map.of("outer", cyclicMap)));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freezeMap(cyclicMap));

        List<Object> cyclicList = new ArrayList<>();
        cyclicList.add(new ArrayList<>(List.of(cyclicList)));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(cyclicList, UnaryOperator.identity()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0545")
    void freezeOverloadSnapshotsAndRejectsNullTransform() {
        List<@Nullable Object> mutable = new ArrayList<>(Arrays.asList("a", null));
        List<?> frozen = assertInstanceOf(List.class, FrozenValues.freeze(mutable));
        mutable.add("b");
        assertEquals(Arrays.asList("a", null), frozen);
        assertNull(FrozenValues.freeze(null));
        assertThrows(NullPointerException.class, () -> FrozenValues.freeze("x", nullValue()));
        assertThrows(NullPointerException.class, () -> FrozenValues.freezeMap(Map.of("k", "v"), nullValue()));
        assertThrows(NullPointerException.class, () -> FrozenValues.freezeMap(null, nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0546")
    void cyclicTransformOutputsAreRejectedAsIllegalArgument() {
        class Node {
            @Nullable Node child;
        }
        Node self = new Node();
        self.child = self;
        UnaryOperator<@Nullable Object> nodeToMap = value -> {
            if (value instanceof Node n) {
                Map<String, @Nullable Object> mapped = new LinkedHashMap<>();
                mapped.put("child", n.child);
                return mapped;
            }
            return value;
        };
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(self, nodeToMap));

        // Generative wrapping transform must terminate immediately with IllegalArgumentException (no infinite loop/OOM).
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze("seed", List::of));

        // Defensive-copy transform terminates in a single step per value and returns an unmodifiable snapshot.
        List<String> source = new ArrayList<>(List.of("a", "b"));
        List<?> copied = assertInstanceOf(List.class, FrozenValues.freeze(source, v -> v instanceof List<?> l ? new ArrayList<>(l) : v));
        source.add("c");
        assertEquals(List.of("a", "b"), copied);
        assertThrows(UnsupportedOperationException.class, copied::clear);

        // Shared DAG with transforming wrapper nodes must still succeed.
        Node leaf = new Node();
        Map<String, Object> dag = new LinkedHashMap<>();
        dag.put("left", leaf);
        dag.put("right", leaf);
        Map<String, @Nullable Object> frozen = FrozenValues.freezeMap(dag, nodeToMap);
        assertNotNull(frozen);
        assertEquals(Map.of("left", Map.of(), "right", Map.of()), frozen.entrySet().stream()
                .collect(LinkedHashMap::new, (m, e) -> m.put(e.getKey(), ((Map<?, ?>) Objects.requireNonNull(e.getValue())).get("child") == null ? Map.of() : e.getValue()), Map::putAll));
    }

    /** A shallow copy is of the one container: its order and null values are kept and it does not change with the original, the elements are the given ones. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0547")
    void aListAndAMapAreSnapshots() {
        List<@Nullable String> list = new ArrayList<>(Arrays.asList("b", null, "a"));
        Map<String, @Nullable String> map = new LinkedHashMap<>();
        map.put("second", null);
        map.put("first", "value");
        List<@Nullable String> keptList = FrozenValues.shallowList(list);
        Map<String, @Nullable String> keptMap = FrozenValues.shallowMap(map);
        list.add("changed");
        map.put("first", "changed");

        assertEquals(Arrays.asList("b", null, "a"), keptList);
        assertEquals(List.of("second", "first"), List.copyOf(keptMap.keySet()));
        assertEquals("value", keptMap.get("first"));
        assertThrows(UnsupportedOperationException.class, keptList::clear);
        assertThrows(UnsupportedOperationException.class, keptMap::clear);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0548")
    void noListAndNoMapStayNone() {
        assertNull(FrozenValues.shallowList(null));
        assertNull(FrozenValues.shallowMap(null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0054")
    void whatWouldBeMergedIsRefused() {
        Set<Object> arrays = new LinkedHashSet<>(List.of(new int[] {1}, new int[] {1}));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(arrays));
        Map<Object, Object> byArray = new LinkedHashMap<>();
        byArray.put(new int[] {1}, "a");
        byArray.put(new int[] {1}, "b");
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(byArray));
        Map<String, Object> equalNames = new IdentityHashMap<>();
        equalNames.put(String.copyValueOf("name".toCharArray()), "a");
        equalNames.put(String.copyValueOf("name".toCharArray()), "b");
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freezeMap(equalNames));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0055")
    void aValueNestedTooDeepIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(nested(10_000)));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freezeMap(Map.of("deep", nested(10_000))));
        assertNotNull(FrozenValues.freeze(nested(FrozenValues.DEFAULT_MAX_DEPTH)));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(nested(FrozenValues.DEFAULT_MAX_DEPTH + 1)));
        assertNotNull(FrozenValues.freeze(nested(2), UnaryOperator.identity(), 2));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze(nested(3), UnaryOperator.identity(), 2));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freezeMap(Map.of("deep", nested(2)), UnaryOperator.identity(), 2));
        assertThrows(IllegalArgumentException.class, () -> FrozenValues.freeze("value", UnaryOperator.identity(), -1));
    }

    /** A text inside {@code lists} lists. */
    private static Object nested(int lists) {
        Object value = "leaf";
        for (int i = 0; i < lists; i++) {
            value = List.of(value);
        }
        return value;
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    private static void assertRefusesAnEntry(Map<String, @Nullable Object> map) {
        assertThrows(UnsupportedOperationException.class, () -> map.put("x", "y"));
    }
}
