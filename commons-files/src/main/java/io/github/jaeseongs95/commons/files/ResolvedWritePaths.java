// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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

    public ResolvedWritePaths {
        // the order of the paths is the order a verdict names them in
        candidateKeys = Collections.unmodifiableMap(new LinkedHashMap<>(candidateKeys));
        activeKeys = Collections.unmodifiableSet(new LinkedHashSet<>(activeKeys));
        unresolvable = List.copyOf(unresolvable);
    }
}
