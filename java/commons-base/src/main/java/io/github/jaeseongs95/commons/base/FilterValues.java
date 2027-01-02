// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * The values of a filter that takes several: any of them lets a row through, and none is a filter that is not given. A filter keeps them without repeats and in one order,
 * so that what is derived from it, such as the key of a cursor, does not depend on the order an address names them.
 */
public final class FilterValues {
    private FilterValues() {
    }

    /**
     * The texts that are given, without their invisible edges ({@link VisibleText#token}), without repeats and sorted. A {@code null} or blank text is no value.
     *
     * @param raw the texts, or {@code null}
     * @return the values, empty for {@code null}
     */
    public static List<String> given(@Nullable Collection<? extends @Nullable String> raw) {
        return raw == null ? List.of() : raw.stream().map(VisibleText::token).filter(value -> !value.isEmpty()).distinct().sorted().toList();
    }

    /**
     * What each {@linkplain #given given} text stands for, without repeats, in the order of the texts.
     *
     * @param <T> the type of a value
     * @param raw the texts, or {@code null}
     * @param parse reads one text; what it throws reaches the caller
     * @return the values
     */
    public static <T> List<T> parsed(@Nullable Collection<? extends @Nullable String> raw, Function<String, T> parse) {
        return given(raw).stream().map(parse).distinct().toList();
    }

    /**
     * The values without repeats, in their natural order.
     *
     * @param <T> the type of a value
     * @param values the values, none {@code null}, or {@code null}
     * @return the values, empty for {@code null}
     */
    public static <T extends Comparable<? super T>> List<T> sorted(@Nullable Collection<T> values) {
        return sorted(values, Comparator.naturalOrder());
    }

    /**
     * The values without repeats, in the given order.
     *
     * @param <T> the type of a value
     * @param values the values, none {@code null}, or {@code null}
     * @param order the order
     * @return the values, empty for {@code null}
     */
    public static <T> List<T> sorted(@Nullable Collection<T> values, Comparator<? super T> order) {
        return values == null ? List.of() : values.stream().distinct().sorted(order).toList();
    }
}
