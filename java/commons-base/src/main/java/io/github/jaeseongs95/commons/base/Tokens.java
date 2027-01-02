// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * Reads the texts of closed sets, by wire token (constants that implement {@link Token}) or by constant name. A text matches exactly or not at all. How an unknown text is
 * refused is the caller's; {@link #allowed} gives the texts it can name.
 */
public final class Tokens {
    private Tokens() {
    }

    /**
     * The constant of a wire token.
     *
     * @param <T> the type of the constants
     * @param raw the text, or {@code null}
     * @param values the constants
     * @return the constant, empty when none has this token
     * @throws NullPointerException when {@code values} is {@code null}
     */
    public static <T extends Enum<T> & Token> Optional<T> find(@Nullable String raw, T[] values) {
        return Arrays.stream(values).filter(value -> Objects.equals(value.token(), raw)).findFirst();
    }

    /**
     * The constant of a constant name, for a set that has no wire token of its own.
     *
     * @param <T> the type of the constants
     * @param raw the text, or {@code null}
     * @param values the constants
     * @return the constant, empty when none has this name
     * @throws NullPointerException when {@code values} is {@code null}
     */
    public static <T extends Enum<T>> Optional<T> findByName(@Nullable String raw, T[] values) {
        return Arrays.stream(values).filter(value -> value.name().equals(raw)).findFirst();
    }

    /**
     * The wire tokens of the constants, in their order.
     *
     * @param <T> the type of the constants
     * @param values the constants
     * @return the tokens
     * @throws NullPointerException when {@code values} is {@code null}
     */
    public static <T extends Enum<T> & Token> List<String> allowed(T[] values) {
        return Arrays.stream(values).map(Token::token).toList();
    }
}
