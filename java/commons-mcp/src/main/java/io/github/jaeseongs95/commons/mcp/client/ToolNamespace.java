// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.client;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Resolves the names of tools against a server that lists them directly or one that puts a prefix with an underscore in front of each. */
public final class ToolNamespace {

    private ToolNamespace() {
    }

    /**
     * Finds the namespace that holds all of the required tools. The unprefixed names win over prefixed ones.
     *
     * @param listed the names that the server lists
     * @param required the names that are needed
     * @return the one namespace, or why there is none
     */
    public static Resolution resolve(List<String> listed, List<String> required) {
        Set<String> available = Set.copyOf(listed);
        Set<String> candidates = new LinkedHashSet<>();
        candidates.add("");
        for (String exposed : listed) {
            for (String name : required) {
                if (exposed.endsWith("_" + name)) {
                    candidates.add(exposed.substring(0, exposed.length() - name.length()));
                }
            }
        }
        List<String> complete = candidates.stream().filter(prefix -> matches(available, required, prefix) == required.size()).sorted().toList();
        if (complete.contains("")) {
            return new Resolution.Found("", listed);
        }
        if (complete.size() == 1) {
            return new Resolution.Found(complete.getFirst(), listed);
        }
        if (complete.size() > 1) {
            return new Resolution.Ambiguous(complete);
        }
        String closest = candidates.stream().max(Comparator.comparingInt(prefix -> matches(available, required, prefix))).orElse("");
        return new Resolution.Missing(required.stream().filter(name -> !available.contains(closest + name)).toList());
    }

    private static int matches(Set<String> available, List<String> required, String prefix) {
        int count = 0;
        for (String name : required) {
            if (available.contains(prefix + name)) {
                count++;
            }
        }
        return count;
    }
}
