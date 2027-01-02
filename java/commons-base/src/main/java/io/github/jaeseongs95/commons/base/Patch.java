// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * A field of an edit: either not mentioned ({@link Absent}), which keeps what is there, or set to a value ({@link Set}), which may be {@code null} and so clears the field.
 *
 * @param <T> the type of the value
 */
public sealed interface Patch<T> {

    /**
     * A field that the edit does not mention.
     *
     * @param <T> the type of the value
     */
    record Absent<T>() implements Patch<T> {
    }

    /**
     * A field that the edit sets.
     *
     * @param <T> the type of the value
     * @param value the new value, {@code null} to clear the field
     */
    record Set<T>(@Nullable T value) implements Patch<T> {
    }

    /**
     * The patch of a field that is not mentioned.
     *
     * @param <T> the type of the value
     * @return the patch
     */
    static <T> Patch<T> absent() {
        return new Absent<>();
    }

    /**
     * The patch that sets a value.
     *
     * @param <T> the type of the value
     * @param value the new value, or {@code null}
     * @return the patch
     */
    static <T> Patch<T> set(@Nullable T value) {
        return new Set<>(value);
    }

    /**
     * The value of the field after the edit.
     *
     * @param current the value before the edit
     * @return the new value when set, otherwise the current one
     */
    default @Nullable T orElse(@Nullable T current) {
        return switch (this) {
            case Absent<T> _ -> current;
            case Set<T> set -> set.value();
        };
    }

    /**
     * The value of the field when there is none before the edit, as for a row that is created.
     *
     * @return the new value when set, otherwise {@code null}
     */
    default @Nullable T orNull() {
        return orElse(null);
    }

    /**
     * The same patch of another type.
     *
     * @param <R> the other type
     * @param conversion converts a value that is set, {@code null} included
     * @return an absent patch when this one is, otherwise one that sets the converted value
     */
    default <R> Patch<R> map(Function<@Nullable T, @Nullable R> conversion) {
        return switch (this) {
            case Absent<T> _ -> absent();
            case Set<T> set -> set(conversion.apply(set.value()));
        };
    }

    /**
     * Whether the edit mentions the field.
     *
     * @return {@code true} for a value that is set, {@code null} included
     */
    default boolean mentioned() {
        return this instanceof Set<T>;
    }

    /**
     * Whether the edit gives the field a value.
     *
     * @return {@code true} when a value other than {@code null} is set
     */
    default boolean hasValue() {
        return this instanceof Set<T>(var value) && value != null;
    }
}
