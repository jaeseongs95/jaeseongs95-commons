// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Where the paths of one judgment physically land, as they were read from the file system.
 *
 * @param candidateKeys the keys of the places of each write path, by the path as the caller wrote it
 * @param activeKeys the keys of the places of the active paths
 * @param unresolvable the paths whose place is not known
 */
public record ResolvedWritePaths(Map<String, Set<String>> candidateKeys, Set<String> activeKeys, List<String> unresolvable) {
    /** Nothing to write: no path was read. */
    public static final ResolvedWritePaths NONE = new ResolvedWritePaths(Map.of(), Set.of(), List.of());

    /**
     * Creates an immutable snapshot preserving iteration order of all maps, sets and lists.
     *
     * @param candidateKeys the keys of the places of each write path, by the path as the caller wrote it
     * @param activeKeys the keys of the places of the active paths
     * @param unresolvable the paths whose place is not known
     * @throws NullPointerException when any container, map key, map value or element is {@code null}
     */
    public ResolvedWritePaths {
        Objects.requireNonNull(candidateKeys, "candidateKeys");
        Objects.requireNonNull(activeKeys, "activeKeys");
        Objects.requireNonNull(unresolvable, "unresolvable");
        // the order of the paths is the order a verdict names them in
        Map<String, Set<String>> copiedCandidates = LinkedHashMap.newLinkedHashMap(candidateKeys.size());
        for (Map.Entry<String, Set<String>> entry : candidateKeys.entrySet()) {
            String key = Objects.requireNonNull(entry.getKey(), "candidateKeys key");
            Set<String> targets = Objects.requireNonNull(entry.getValue(), "candidateKeys value");
            Set<String> copiedTargets = LinkedHashSet.newLinkedHashSet(targets.size());
            for (String target : targets) {
                copiedTargets.add(Objects.requireNonNull(target, "candidateKeys target"));
            }
            copiedCandidates.put(key, Collections.unmodifiableSet(copiedTargets));
        }
        candidateKeys = Collections.unmodifiableMap(copiedCandidates);
        Set<String> copiedActive = LinkedHashSet.newLinkedHashSet(activeKeys.size());
        for (String key : activeKeys) {
            copiedActive.add(Objects.requireNonNull(key, "activeKeys element"));
        }
        activeKeys = Collections.unmodifiableSet(copiedActive);
        unresolvable = List.copyOf(unresolvable);
    }
}
