// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The one list of the deprecated parts of a contract, which every place that tells a user about a deprecation reads, so that it is shown everywhere or nowhere.
 *
 * @param <K> the type of the kinds
 */
public final class Deprecations<K> {
    private final List<Deprecation<K>> entries;

    /**
     * The list of the entries.
     *
     * @param entries the entries, in the order they are listed in
     * @throws IllegalArgumentException when one kind names the same part twice
     */
    public Deprecations(List<Deprecation<K>> entries) {
        Set<List<Object>> seen = new HashSet<>();
        for (Deprecation<K> entry : entries) {
            if (!seen.add(List.of(entry.kind(), entry.name()))) {
                throw new IllegalArgumentException("deprecated twice: " + entry.kind() + " " + entry.name());
            }
        }
        this.entries = List.copyOf(entries);
    }

    /**
     * Every entry, in the order of the list.
     *
     * @return the entries
     */
    public List<Deprecation<K>> all() {
        return entries;
    }

    /**
     * The deprecation of a part.
     *
     * @param kind the kind of the part
     * @param name its name
     * @return the entry, empty when the part is not deprecated
     */
    public Optional<Deprecation<K>> find(K kind, String name) {
        return entries.stream().filter(entry -> Objects.equals(entry.kind(), kind) && entry.name().equals(name)).findFirst();
    }

    /**
     * The deprecations of one kind, in the order of the list.
     *
     * @param kind the kind
     * @return the entries of that kind
     */
    public List<Deprecation<K>> of(K kind) {
        return entries.stream().filter(entry -> Objects.equals(entry.kind(), kind)).toList();
    }
}
