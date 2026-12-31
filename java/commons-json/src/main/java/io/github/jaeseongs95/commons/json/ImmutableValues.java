// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/** Snapshots JSON collections without changing their order or null values. */
public final class ImmutableValues {
    private ImmutableValues() {
    }

    /**
     * Returns an unmodifiable copy of the list, which may hold {@code null} elements; {@code null} stays {@code null}.
     *
     * @param <T> the element type (may be nullable)
     * @param values the list to snapshot, or {@code null}
     * @return an unmodifiable copy of {@code values}, or {@code null} when {@code values} is {@code null}
     */
    public static <T extends @Nullable Object> @Nullable List<T> list(@Nullable List<T> values) {
        return values == null ? null : values.stream().toList();
    }

    /**
     * Returns an unmodifiable copy of the map in its iteration order, which may hold {@code null} values; {@code null} stays {@code null}.
     *
     * @param <K> the key type
     * @param <V> the value type (may be nullable)
     * @param values the map to snapshot, or {@code null}
     * @return an unmodifiable copy of {@code values}, or {@code null} when {@code values} is {@code null}
     */
    public static <K, V extends @Nullable Object> @Nullable Map<K, V> map(@Nullable Map<K, V> values) {
        return values == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * Deeply freezes a JSON-compatible value via {@link ImmutableJson#freeze(Object)}.
     *
     * @param value the value to freeze, or {@code null}
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null}
     * @throws IllegalArgumentException when a nested container cycles
     */
    public static @Nullable Object json(@Nullable Object value) {
        return ImmutableJson.freeze(value);
    }

    /**
     * Deeply freezes a string-keyed map of JSON-compatible values via {@link ImmutableJson#freezeMap(Map)}.
     *
     * @param value the map to freeze, or {@code null}
     * @return an unmodifiable deep snapshot of {@code value}, or {@code null} when {@code value} is {@code null}
     * @throws IllegalArgumentException when a nested container cycles
     */
    public static @Nullable Map<String, @Nullable Object> jsonMap(@Nullable Map<String, ?> value) {
        return ImmutableJson.freezeMap(value);
    }
}
