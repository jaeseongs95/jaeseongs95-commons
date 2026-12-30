// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** {@link ResolvedWritePaths} preserves iteration order, deeply snapshots mutable inputs and rejects nulls. */
@VeridgerKind("UNIT")
class ResolvedWritePathsTest {
    @Test
    void noneIsEmpty() {
        assertTrue(ResolvedWritePaths.NONE.candidateKeys().isEmpty());
        assertTrue(ResolvedWritePaths.NONE.activeKeys().isEmpty());
        assertTrue(ResolvedWritePaths.NONE.unresolvable().isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0019")
    void orderIsPreservedAndAllContainersAreDeeplyImmutable() {
        Set<String> firstTargets = new LinkedHashSet<>(List.of("/z", "/a"));
        Set<String> secondTargets = new LinkedHashSet<>(List.of("/m"));
        Map<String, Set<String>> candidates = new LinkedHashMap<>();
        candidates.put("second", secondTargets);
        candidates.put("first", firstTargets);
        Set<String> active = new LinkedHashSet<>(List.of("/active-b", "/active-a"));
        List<String> unresolvable = new ArrayList<>(List.of("bad-2", "bad-1"));

        ResolvedWritePaths resolved = new ResolvedWritePaths(candidates, active, unresolvable);

        // Mutate original inputs after construction.
        candidates.put("third", Set.of("/new"));
        firstTargets.add("/mutated");
        active.add("/mutated-active");
        unresolvable.add("mutated-bad");

        assertEquals(List.of("second", "first"), List.copyOf(resolved.candidateKeys().keySet()));
        assertEquals(List.of("/z", "/a"), List.copyOf(resolved.candidateKeys().get("first")));
        assertEquals(List.of("/m"), List.copyOf(resolved.candidateKeys().get("second")));
        assertEquals(List.of("/active-b", "/active-a"), List.copyOf(resolved.activeKeys()));
        assertEquals(List.of("bad-2", "bad-1"), resolved.unresolvable());

        // Verify returned containers reject mutation.
        assertThrows(UnsupportedOperationException.class, () -> resolved.candidateKeys().clear());
        assertThrows(UnsupportedOperationException.class, () -> resolved.candidateKeys().get("first").add("/x"));
        assertThrows(UnsupportedOperationException.class, () -> resolved.activeKeys().add("/x"));
        assertThrows(UnsupportedOperationException.class, () -> resolved.unresolvable().add("x"));
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    void nullsInContainersKeysValuesOrElementsAreRejected() {
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(nullValue(), Set.of(), List.of()));
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(Map.of(), nullValue(), List.of()));
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(Map.of(), Set.of(), nullValue()));

        Map<String, Set<String>> nullKey = new LinkedHashMap<>();
        nullKey.put(null, Set.of("/a"));
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(nullKey, Set.of(), List.of()));

        Map<String, Set<String>> nullValue = new LinkedHashMap<>();
        nullValue.put("k", null);
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(nullValue, Set.of(), List.of()));

        Set<String> withNullTarget = new LinkedHashSet<>();
        withNullTarget.add(null);
        Map<String, Set<String>> nullInnerElement = new LinkedHashMap<>();
        nullInnerElement.put("k", withNullTarget);
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(nullInnerElement, Set.of(), List.of()));

        Set<String> nullActive = new LinkedHashSet<>();
        nullActive.add(null);
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(Map.of(), nullActive, List.of()));

        List<String> nullUnresolvable = new ArrayList<>();
        nullUnresolvable.add(null);
        assertThrows(NullPointerException.class, () -> new ResolvedWritePaths(Map.of(), Set.of(), nullUnresolvable));
    }
}
