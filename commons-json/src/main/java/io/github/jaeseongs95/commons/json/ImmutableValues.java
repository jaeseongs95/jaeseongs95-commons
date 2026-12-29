// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Snapshots JSON collections without changing their order or null values. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ImmutableValues {
    /** An unmodifiable copy of the list, which may hold nulls; no list stays no list. */
    public static <T> @Nullable List<T> list(@Nullable List<T> values) {
        return values == null ? null : values.stream().toList();
    }

    /** An unmodifiable copy of the map in its order, which may hold null values; no map stays no map. */
    public static <K, V> @Nullable Map<K, V> map(@Nullable Map<K, V> values) {
        return values == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /** {@link ImmutableJson#freeze(Object)}. */
    public static @Nullable Object json(@Nullable Object value) {
        return ImmutableJson.freeze(value);
    }

    /** {@link ImmutableJson#freezeMap(Map)}. */
    public static @Nullable Map<String, @Nullable Object> jsonMap(@Nullable Map<String, ?> value) {
        return ImmutableJson.freezeMap(value);
    }
}
