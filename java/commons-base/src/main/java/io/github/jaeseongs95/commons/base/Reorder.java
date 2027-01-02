// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Moving one entry of a list whose order is stored as numbers: which numbers change when the entries are numbered {@code 1..n} again. */
public final class Reorder {

    private Reorder() {
    }

    /**
     * Where an entry is moved to.
     *
     * @param <K> the type of a key
     */
    public sealed interface Placement<K> {

        /**
         * Right before another entry.
         *
         * @param <K> the type of a key
         * @param anchor the key of the other entry
         * @return the place
         */
        static <K> Placement<K> before(K anchor) {
            return new Before<>(anchor);
        }

        /**
         * Right after another entry.
         *
         * @param <K> the type of a key
         * @param anchor the key of the other entry
         * @return the place
         */
        static <K> Placement<K> after(K anchor) {
            return new After<>(anchor);
        }

        /**
         * The first place.
         *
         * @param <K> the type of a key
         * @return the place
         */
        static <K> Placement<K> first() {
            return new First<>();
        }

        /**
         * The last place.
         *
         * @param <K> the type of a key
         * @return the place
         */
        static <K> Placement<K> last() {
            return new Last<>();
        }

        /**
         * Right before another entry.
         *
         * @param <K> the type of a key
         * @param anchor the key of the other entry
         */
        record Before<K>(K anchor) implements Placement<K> {
            /** Refuses a {@code null} anchor. */
            public Before {
                Objects.requireNonNull(anchor, "anchor");
            }
        }

        /**
         * Right after another entry.
         *
         * @param <K> the type of a key
         * @param anchor the key of the other entry
         */
        record After<K>(K anchor) implements Placement<K> {
            /** Refuses a {@code null} anchor. */
            public After {
                Objects.requireNonNull(anchor, "anchor");
            }
        }

        /**
         * The first place.
         *
         * @param <K> the type of a key
         */
        record First<K>() implements Placement<K> {
        }

        /**
         * The last place.
         *
         * @param <K> the type of a key
         */
        record Last<K>() implements Placement<K> {
        }
    }

    /**
     * The new numbers after one entry is moved: the entries are numbered {@code 1..n} in their new order, and only those whose number changes are returned. The place of
     * the moved entry afterwards is its new number when the result holds it, and its old number otherwise.
     *
     * @param <K> the type of a key
     * @param current the keys of all entries in their present order
     * @param numbers the stored number of each key; a key without one counts as changed
     * @param moved the key of the entry that is moved
     * @param to where it goes
     * @return the keys that change, each with its new number, in the new order; empty when nothing changes
     * @throws NullPointerException when an argument or a key is {@code null}
     * @throws IllegalArgumentException when {@code current} has a key twice, when {@code moved} or the anchor of {@code to} is not in it, or when the anchor is the moved
     *     entry itself
     */
    public static <K> Map<K, Long> changes(List<K> current, Map<K, Long> numbers, K moved, Placement<K> to) {
        Objects.requireNonNull(numbers, "numbers");
        Objects.requireNonNull(moved, "moved");
        Objects.requireNonNull(to, "to");
        List<K> order = new ArrayList<>(List.copyOf(current));
        if (new HashSet<>(order).size() != order.size()) {
            throw new IllegalArgumentException("a key stands twice in the list");
        }
        if (!order.remove(moved)) {
            throw new IllegalArgumentException("the moved entry is not in the list");
        }
        int at = switch (to) {
            case Placement.Before<K>(K anchor) -> indexOfAnchor(order, anchor);
            case Placement.After<K>(K anchor) -> indexOfAnchor(order, anchor) + 1;
            case Placement.First<K>() -> 0;
            case Placement.Last<K>() -> order.size();
        };
        order.add(at, moved);
        Map<K, Long> changed = new LinkedHashMap<>();
        for (int index = 0; index < order.size(); index++) {
            long number = index + 1L;
            K key = order.get(index);
            Long stored = numbers.get(key);
            if (stored == null || stored != number) {
                changed.put(key, number);
            }
        }
        return changed;
    }

    private static <K> int indexOfAnchor(List<K> others, K anchor) {
        int index = others.indexOf(anchor);
        if (index < 0) {
            throw new IllegalArgumentException("the anchor is not another entry of the list");
        }
        return index;
    }
}
