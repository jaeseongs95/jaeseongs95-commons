// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The fingerprint of shown values; pages carry it, so it is pinned here. */
@VeridgerKind("UNIT")
class FingerprintsTest {

    // TODO-CASE the fingerprint of values is the stored one, digit for digit
    @Test
    void theFingerprintDoesNotChange() {
        // the SHA-256 of "3:abc-[2:1:a2:424:true"
        assertEquals("b77c1bb9f06fec8ccb11f401ef5991994549e56b47ae28dd8180d41eb44d7808", Fingerprints.of("abc", null, List.of("a", 42), true));
        // a half of a surrogate pair counts with the three bytes of its code point, not as the replacement character
        assertEquals("7c008d32601fa1a5628c572656f7d54bf679b42d49a07a2f4fe5d18aefdbd826", Fingerprints.of("a\uD800b"));
        assertNotEquals(Fingerprints.of("a\uD800b"), Fingerprints.of("a?b"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Fingerprints.of());
    }

    static Stream<Arguments> differentValues() {
        return Stream.of(
                Arguments.of("an absent value and an empty text", new Object[] {null}, new Object[] {""}),
                Arguments.of("an absent value and its mark as a text", new Object[] {null}, new Object[] {"-"}),
                Arguments.of("the border between two texts", new Object[] {"ab", "c"}, new Object[] {"a", "bc"}),
                Arguments.of("a text that looks like two", new Object[] {"a1:b"}, new Object[] {"a", "b"}),
                Arguments.of("the border between two items", new Object[] {List.of("ab", "c")}, new Object[] {List.of("a", "bc")}),
                Arguments.of("an item and the value after the list", new Object[] {List.of("a", "b"), "c"}, new Object[] {List.of("a"), "b", "c"}),
                Arguments.of("no item and an empty item", new Object[] {List.of()}, new Object[] {List.of("")}),
                Arguments.of("the order of the items", new Object[] {List.of("a", "b")}, new Object[] {List.of("b", "a")}),
                Arguments.of("an absent value first or last", new Object[] {null, "a"}, new Object[] {"a", null}));
    }

    // TODO-CASE values that differ have different fingerprints, also when only an absent value or a border differs
    @ParameterizedTest(name = "{0}")
    @MethodSource("differentValues")
    void valuesThatDifferHaveDifferentFingerprints(String difference, Object[] left, Object[] right) {
        assertNotEquals(Fingerprints.of(left), Fingerprints.of(right), difference);
        assertEquals(Fingerprints.of(left), Fingerprints.of(Arrays.copyOf(left, left.length)));
    }

    // TODO-CASE a value whose text would differ between runs is refused, on its own and inside a list
    @Test
    void aValueWithoutAStableTextIsRefused() {
        for (Object unstable : List.of(Set.of("a", "b"), new HashMap<>(Map.of("a", 1)), new HashMap<>(Map.of("a", 1)).values(), new String[] {"a"}, new byte[] {1})) {
            assertThrows(IllegalArgumentException.class, () -> Fingerprints.of(unstable), unstable.getClass().getName());
            assertThrows(IllegalArgumentException.class, () -> Fingerprints.of(List.of(unstable)), unstable.getClass().getName());
        }
        assertDoesNotThrow(() -> Fingerprints.of(new LinkedHashSet<>(List.of("b", "a")), new TreeMap<>(Map.of("a", 1))));
        assertEquals(Fingerprints.of(new LinkedHashSet<>(List.of("a", "b"))), Fingerprints.of(List.of("a", "b")));
    }
}
