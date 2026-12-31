// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * Immutable result of compiling a closed ANSI SQL statement for a target database product.
 * Pairs the emitted JDBC SQL (with positional {@code ?} placeholders) with the exact sequence of
 * named parameter identifiers corresponding to each placeholder.
 *
 * @param sql the compiled target SQL statement with positional {@code ?} placeholders
 * @param bindOrder the ordered list of parameter names matching each {@code ?} in {@code sql}
 */
public record CompiledQuery(@Untainted String sql, List<String> bindOrder) {
    /**
     * Validates non-nullness and defensively copies {@code bindOrder}.
     *
     * @throws NullPointerException if {@code sql}, {@code bindOrder}, or any element of
     *     {@code bindOrder} is {@code null}
     */
    public CompiledQuery {
        Objects.requireNonNull(sql, "sql");
        bindOrder = List.copyOf(Objects.requireNonNull(bindOrder, "bindOrder"));
    }

    /**
     * Resolves a map of named parameter values into a positional JDBC argument array matching
     * {@link #bindOrder()}. Repeated parameter names in {@link #bindOrder()} map to the same
     * value at each occurrence. {@code null} parameter values are permitted.
     *
     * @param values the named parameter values to bind
     * @return a positional array whose length equals {@code bindOrder().size()}
     * @throws NullPointerException if {@code values} is {@code null}
     * @throws IllegalArgumentException if any declared parameter is missing or any unexpected
     *     parameter key is present
     */
    public @Nullable Object[] bind(Map<String, @Nullable Object> values) {
        Objects.requireNonNull(values, "values");
        Set<String> declared = HashSet.newHashSet(bindOrder.size());
        declared.addAll(bindOrder);
        for (String name : declared) {
            if (!values.containsKey(name)) {
                throw new IllegalArgumentException("Missing required query parameter.");
            }
        }
        for (String key : values.keySet()) {
            if (!declared.contains(key)) {
                throw new IllegalArgumentException("Unexpected query parameter.");
            }
        }
        @Nullable Object[] result = new @Nullable Object[bindOrder.size()];
        for (int i = 0; i < bindOrder.size(); i++) {
            result[i] = values.get(bindOrder.get(i));
        }
        return result;
    }
}
