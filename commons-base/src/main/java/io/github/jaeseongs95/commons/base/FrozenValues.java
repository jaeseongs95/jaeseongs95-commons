// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.jspecify.annotations.Nullable;

/**
 * Deeply snapshots mutable containers (maps, lists, sets, other collections and arrays) into unmodifiable views while preserving
 * insertion order and {@code null} elements or values. Pure JDK so domain types can enforce immutability without framework imports.
 */
public final class FrozenValues {
    private FrozenValues() {
    }

    /**
     * Deeply freezes {@code value} into unmodifiable JDK containers without transforming element types.
     *
     * @param value the value to snapshot, or {@code null}
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} contains a cyclic container
     */
    public static @Nullable Object freeze(@Nullable Object value) {
        return freeze(value, UnaryOperator.identity());
    }

    /**
     * Deeply freezes {@code value}, applying {@code transform} before container inspection so boundary layers can convert
     * library-specific mutable trees (such as JSON nodes) into standard collections or scalars.
     *
     * @param value the value to snapshot, or {@code null}
     * @param transform an operator applied repeatedly until stable before freezing containers
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null} or transforms to {@code null}
     * @throws NullPointerException when {@code transform} is {@code null}
     * @throws IllegalArgumentException when {@code value} contains a cyclic container or {@code transform} cycles
     */
    public static @Nullable Object freeze(@Nullable Object value, UnaryOperator<@Nullable Object> transform) {
        Objects.requireNonNull(transform, "transform");
        return freeze(value, transform, new IdentityHashMap<>());
    }

    /**
     * Deeply freezes a string-keyed map, preserving {@code null} input as {@code null} and keeping entry order and {@code null} values.
     *
     * @param values the map to snapshot, or {@code null}
     * @return an unmodifiable deep snapshot of {@code values}, or {@code null} when {@code values} is {@code null}
     * @throws IllegalArgumentException when a nested container cycles
     */
    public static @Nullable Map<String, @Nullable Object> freezeMap(@Nullable Map<String, ?> values) {
        return freezeMap(values, UnaryOperator.identity());
    }

    /**
     * Deeply freezes a string-keyed map using {@code transform} for non-JDK values; {@code null} input stays {@code null}.
     *
     * @param values the map to snapshot, or {@code null}
     * @param transform an operator applied before inspecting each nested value
     * @return an unmodifiable deep snapshot of {@code values}, or {@code null} when {@code values} is {@code null}
     * @throws NullPointerException when {@code transform} is {@code null}
     * @throws IllegalArgumentException when a nested container or {@code transform} cycles
     */
    public static @Nullable Map<String, @Nullable Object> freezeMap(@Nullable Map<String, ?> values, UnaryOperator<@Nullable Object> transform) {
        Objects.requireNonNull(transform, "transform");
        if (values == null) {
            return null;
        }
        IdentityHashMap<Object, Boolean> visiting = new IdentityHashMap<>();
        visiting.put(values, Boolean.TRUE);
        try {
            Map<String, @Nullable Object> copy = LinkedHashMap.newLinkedHashMap(values.size());
            values.forEach((key, item) -> copy.put(key, freeze(item, transform, visiting)));
            return Collections.unmodifiableMap(copy);
        } finally {
            visiting.remove(values);
        }
    }

    private static @Nullable Object freeze(@Nullable Object value, UnaryOperator<@Nullable Object> transform, IdentityHashMap<Object, Boolean> visiting) {
        if (value == null) {
            return null;
        }
        Object current = unwrap(value, transform);
        return switch (current) {
            case null -> null;
            case Map<?, ?> map -> enter(current, visiting, () -> freezeMapEntries(map, transform, visiting));
            case List<?> list -> enter(current, visiting, () -> freezeList(list, transform, visiting));
            case Set<?> set -> enter(current, visiting, () -> freezeSet(set, transform, visiting));
            case Collection<?> collection -> enter(current, visiting, () -> freezeList(collection, transform, visiting));
            default -> current.getClass().isArray() ? enter(current, visiting, () -> freezeArray(current, transform, visiting)) : current;
        };
    }

    private static @Nullable Object unwrap(Object value, UnaryOperator<@Nullable Object> transform) {
        Object current = value;
        IdentityHashMap<Object, Boolean> seen = null;
        while (current != null) {
            Object next = transform.apply(current);
            if (next == current) {
                return current;
            }
            if (seen == null) {
                seen = new IdentityHashMap<>();
            }
            if (seen.put(current, Boolean.TRUE) != null) {
                throw new IllegalArgumentException("Cyclic transform cannot be frozen");
            }
            current = next;
        }
        return null;
    }

    private static <T> T enter(Object container, IdentityHashMap<Object, Boolean> visiting, java.util.function.Supplier<T> action) {
        if (visiting.put(container, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("Cyclic container cannot be frozen");
        }
        try {
            return action.get();
        } finally {
            visiting.remove(container);
        }
    }

    private static Map<@Nullable Object, @Nullable Object> freezeMapEntries(Map<?, ?> map, UnaryOperator<@Nullable Object> transform, IdentityHashMap<Object, Boolean> visiting) {
        Map<@Nullable Object, @Nullable Object> copy = LinkedHashMap.newLinkedHashMap(map.size());
        map.forEach((key, item) -> copy.put(freeze(key, transform, visiting), freeze(item, transform, visiting)));
        return Collections.unmodifiableMap(copy);
    }

    private static List<@Nullable Object> freezeList(Collection<?> collection, UnaryOperator<@Nullable Object> transform, IdentityHashMap<Object, Boolean> visiting) {
        List<@Nullable Object> copy = new ArrayList<>(collection.size());
        for (Object item : collection) {
            copy.add(freeze(item, transform, visiting));
        }
        return Collections.unmodifiableList(copy);
    }

    private static Set<@Nullable Object> freezeSet(Set<?> set, UnaryOperator<@Nullable Object> transform, IdentityHashMap<Object, Boolean> visiting) {
        Set<@Nullable Object> copy = LinkedHashSet.newLinkedHashSet(set.size());
        for (Object item : set) {
            copy.add(freeze(item, transform, visiting));
        }
        return Collections.unmodifiableSet(copy);
    }

    private static List<@Nullable Object> freezeArray(Object array, UnaryOperator<@Nullable Object> transform, IdentityHashMap<Object, Boolean> visiting) {
        int length = Array.getLength(array);
        List<@Nullable Object> copy = new ArrayList<>(length);
        for (int index = 0; index < length; index++) {
            copy.add(freeze(Array.get(array, index), transform, visiting));
        }
        return Collections.unmodifiableList(copy);
    }
}
