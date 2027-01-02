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
 * Snapshots mutable containers into unmodifiable ones while preserving insertion order and {@code null} elements or values: {@link #freeze} and {@link #freezeMap} take
 * the containers inside containers too (maps, lists, sets, other collections and arrays), {@link #shallowList} and {@link #shallowMap} copy the one container only.
 * Pure JDK so domain types can enforce immutability without framework imports.
 *
 * <p>A deep snapshot holds all that its source holds or is refused: keys or elements that differ in the source but are equal once frozen (two arrays with the same content,
 * for example) would be merged, and a value nested deeper than the limit would end the call with a {@link StackOverflowError}; both are an {@link IllegalArgumentException}.
 */
public final class FrozenValues {
    /** How many containers a value may be nested in, where the caller does not say otherwise. */
    public static final int DEFAULT_MAX_DEPTH = 256;

    private FrozenValues() {
    }

    /**
     * Returns an unmodifiable copy of the list itself, which may hold {@code null} elements; the elements are the same objects. {@code null} stays {@code null}.
     *
     * @param <T> the element type (may be nullable)
     * @param values the list to snapshot, or {@code null}
     * @return an unmodifiable copy of {@code values}, or {@code null} when {@code values} is {@code null}
     */
    public static <T extends @Nullable Object> @Nullable List<T> shallowList(@Nullable List<T> values) {
        return values == null ? null : values.stream().toList();
    }

    /**
     * Returns an unmodifiable copy of the map itself in its iteration order, which may hold {@code null} values; keys and values are the same objects. {@code null} stays {@code null}.
     *
     * @param <K> the key type
     * @param <V> the value type (may be nullable)
     * @param values the map to snapshot, or {@code null}
     * @return an unmodifiable copy of {@code values}, or {@code null} when {@code values} is {@code null}
     */
    public static <K, V extends @Nullable Object> @Nullable Map<K, V> shallowMap(@Nullable Map<K, V> values) {
        return values == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * Deeply freezes {@code value} into unmodifiable JDK containers without transforming element types.
     *
     * @param value the value to snapshot, or {@code null}
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} contains a cyclic container, is nested deeper than {@link #DEFAULT_MAX_DEPTH}, or holds keys or elements that
     *     are equal once frozen
     */
    public static @Nullable Object freeze(@Nullable Object value) {
        return freeze(value, UnaryOperator.identity());
    }

    /**
     * Deeply freezes {@code value}, applying {@code transform} once per non-null value before container inspection so boundary layers can convert
     * library-specific mutable trees (such as JSON nodes) into standard collections or scalars.
     *
     * @param value the value to snapshot, or {@code null}
     * @param transform an operator applied once to each non-null value before freezing containers
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null} or transforms to {@code null}
     * @throws NullPointerException when {@code transform} is {@code null}
     * @throws IllegalArgumentException when {@code value} contains a cyclic container or {@code transform} produces a cyclic reference, is nested deeper than
     *     {@link #DEFAULT_MAX_DEPTH}, or holds keys or elements that are equal once frozen
     */
    public static @Nullable Object freeze(@Nullable Object value, UnaryOperator<@Nullable Object> transform) {
        return freeze(value, transform, DEFAULT_MAX_DEPTH);
    }

    /**
     * {@link #freeze(Object, UnaryOperator)} with another limit of nesting: {@code value} is at depth 0, and what a container at depth {@code n} holds is at depth {@code n + 1}.
     *
     * @param value the value to snapshot, or {@code null}
     * @param transform an operator applied once to each non-null value before freezing containers
     * @param maxDepth the greatest depth a value may be at; not negative, and no larger than the thread's stack holds
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null} or transforms to {@code null}
     * @throws NullPointerException when {@code transform} is {@code null}
     * @throws IllegalArgumentException when {@code maxDepth} is negative, or as {@link #freeze(Object, UnaryOperator)} says, with this limit
     */
    public static @Nullable Object freeze(@Nullable Object value, UnaryOperator<@Nullable Object> transform, int maxDepth) {
        Objects.requireNonNull(transform, "transform");
        return new Freezing(transform, requireDepth(maxDepth)).freeze(value, 0);
    }

    /**
     * Deeply freezes a string-keyed map, preserving {@code null} input as {@code null} and keeping entry order and {@code null} values.
     *
     * @param values the map to snapshot, or {@code null}
     * @return an unmodifiable deep snapshot of {@code values}, or {@code null} when {@code values} is {@code null}
     * @throws IllegalArgumentException as {@link #freeze(Object)} says
     */
    public static @Nullable Map<String, @Nullable Object> freezeMap(@Nullable Map<String, ?> values) {
        return freezeMap(values, UnaryOperator.identity());
    }

    /**
     * Deeply freezes a string-keyed map using {@code transform} once per non-null nested value; {@code null} input stays {@code null}.
     *
     * @param values the map to snapshot, or {@code null}
     * @param transform an operator applied once before inspecting each nested value
     * @return an unmodifiable deep snapshot of {@code values}, or {@code null} when {@code values} is {@code null}
     * @throws NullPointerException when {@code transform} is {@code null}
     * @throws IllegalArgumentException when a nested container or {@code transform} produces a cyclic reference, and as {@link #freeze(Object, UnaryOperator)} says
     */
    public static @Nullable Map<String, @Nullable Object> freezeMap(@Nullable Map<String, ?> values, UnaryOperator<@Nullable Object> transform) {
        return freezeMap(values, transform, DEFAULT_MAX_DEPTH);
    }

    /**
     * {@link #freezeMap(Map, UnaryOperator)} with another limit of nesting: the map is at depth 0.
     *
     * @param values the map to snapshot, or {@code null}
     * @param transform an operator applied once before inspecting each nested value
     * @param maxDepth the greatest depth a value may be at; not negative, and no larger than the thread's stack holds
     * @return an unmodifiable deep snapshot of {@code values}, or {@code null} when {@code values} is {@code null}
     * @throws NullPointerException when {@code transform} is {@code null}
     * @throws IllegalArgumentException when {@code maxDepth} is negative, or as {@link #freeze(Object, UnaryOperator)} says, with this limit
     */
    public static @Nullable Map<String, @Nullable Object> freezeMap(@Nullable Map<String, ?> values, UnaryOperator<@Nullable Object> transform, int maxDepth) {
        Objects.requireNonNull(transform, "transform");
        requireDepth(maxDepth);
        if (values == null) {
            return null;
        }
        Freezing freezing = new Freezing(transform, maxDepth);
        freezing.visiting.put(values, Boolean.TRUE);
        Map<String, @Nullable Object> copy = LinkedHashMap.newLinkedHashMap(values.size());
        values.forEach((key, item) -> copy.put(key, freezing.freeze(item, 1)));
        requireAllKept(copy.size(), values.size());
        return Collections.unmodifiableMap(copy);
    }

    private static int requireDepth(int maxDepth) {
        if (maxDepth < 0) {
            throw new IllegalArgumentException("maxDepth must not be negative: " + maxDepth);
        }
        return maxDepth;
    }

    private static void requireAllKept(int kept, int given) {
        if (kept < given) {
            throw new IllegalArgumentException("Keys or elements that are equal once frozen cannot be kept apart");
        }
    }

    /** One call's walk: the containers on the way down to the current value, which tell a cycle from a value that is shared. */
    private static final class Freezing {
        private final UnaryOperator<@Nullable Object> transform;
        private final int maxDepth;
        private final IdentityHashMap<Object, Boolean> visiting = new IdentityHashMap<>();

        Freezing(UnaryOperator<@Nullable Object> transform, int maxDepth) {
            this.transform = transform;
            this.maxDepth = maxDepth;
        }

        @Nullable Object freeze(@Nullable Object value, int depth) {
            if (depth > maxDepth) {
                throw new IllegalArgumentException("A value nested deeper than " + maxDepth + " cannot be frozen");
            }
            if (value == null) {
                return null;
            }
            if (visiting.put(value, Boolean.TRUE) != null) {
                throw new IllegalArgumentException("Cyclic container or transform cannot be frozen");
            }
            Object current = null;
            boolean addedCurrent = false;
            try {
                current = transform.apply(value);
                if (current == null) {
                    return null;
                }
                if (current != value) {
                    if (visiting.put(current, Boolean.TRUE) != null) {
                        throw new IllegalArgumentException("Cyclic container or transform cannot be frozen");
                    }
                    addedCurrent = true;
                }
                return switch (current) {
                    case Map<?, ?> map -> map(map, depth + 1);
                    case List<?> list -> list(list, depth + 1);
                    case Set<?> set -> set(set, depth + 1);
                    case Collection<?> collection -> list(collection, depth + 1);
                    default -> current.getClass().isArray() ? array(current, depth + 1) : current;
                };
            } finally {
                if (addedCurrent) {
                    visiting.remove(current);
                }
                visiting.remove(value);
            }
        }

        private Map<@Nullable Object, @Nullable Object> map(Map<?, ?> map, int depth) {
            Map<@Nullable Object, @Nullable Object> copy = LinkedHashMap.newLinkedHashMap(map.size());
            map.forEach((key, item) -> copy.put(freeze(key, depth), freeze(item, depth)));
            requireAllKept(copy.size(), map.size());
            return Collections.unmodifiableMap(copy);
        }

        private List<@Nullable Object> list(Collection<?> collection, int depth) {
            List<@Nullable Object> copy = new ArrayList<>(collection.size());
            for (Object item : collection) {
                copy.add(freeze(item, depth));
            }
            return Collections.unmodifiableList(copy);
        }

        private Set<@Nullable Object> set(Set<?> set, int depth) {
            Set<@Nullable Object> copy = LinkedHashSet.newLinkedHashSet(set.size());
            for (Object item : set) {
                copy.add(freeze(item, depth));
            }
            requireAllKept(copy.size(), set.size());
            return Collections.unmodifiableSet(copy);
        }

        private List<@Nullable Object> array(Object array, int depth) {
            int length = Array.getLength(array);
            List<@Nullable Object> copy = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                copy.add(freeze(Array.get(array, index), depth));
            }
            return Collections.unmodifiableList(copy);
        }
    }
}
