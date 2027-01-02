// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * The scope of a list query by an owner of its rows: one chosen owner, an allow-list of those the caller may read, both, or neither. A query with an allow-list and no
 * chosen owner runs once per chunk of the list ({@link InLists}).
 */
public final class AllowList {
    private AllowList() {
    }

    /**
     * Whether the scope lets no row through: an empty allow-list, or a chosen owner outside the allow-list.
     *
     * @param <T> the type of an owner
     * @param chosen the chosen owner, or {@code null}
     * @param allowed the allow-list, or {@code null} for no restriction
     * @return whether no row can match
     */
    public static <T> boolean excludesAll(@Nullable T chosen, @Nullable Set<T> allowed) {
        return allowed != null && (allowed.isEmpty() || (chosen != null && !allowed.contains(chosen)));
    }

    /**
     * Whether the query spans the allow-list (no chosen owner), so that it runs once per chunk of it.
     *
     * @param <T> the type of an owner
     * @param chosen the chosen owner, or {@code null}
     * @param allowed the allow-list, or {@code null}
     * @return whether the query spans the list
     */
    public static <T> boolean spansAllowed(@Nullable T chosen, @Nullable Set<T> allowed) {
        return chosen == null && allowed != null;
    }

    /**
     * The ids of the allow-list in sorted order, cut so that a statement that binds them {@code occurrences} times stays within {@link InLists#DEFAULT}.
     *
     * @param <T> the type of an owner
     * @param allowed the allow-list
     * @param id the id of an owner
     * @param occurrences how often one statement names the list
     * @return the chunks
     * @throws IllegalArgumentException if {@code occurrences} is less than 1
     */
    public static <T> List<List<String>> chunks(Set<T> allowed, Function<T, String> id, int occurrences) {
        return InLists.DEFAULT.chunks(allowed.stream().map(id).sorted().toList(), occurrences);
    }
}
