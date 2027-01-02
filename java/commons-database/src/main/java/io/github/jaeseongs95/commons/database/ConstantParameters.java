// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Enum constants that the SQL of a store compares, as named parameters bound to their stored names ({@code name()}). A fragment names the parameter of a constant with
 * {@link #of}, and a client of {@link #binding} gives every statement every value, so no statement names a parameter and leaves out its value, and the SQL text never holds
 * the stored name of a constant: a constant that is removed fails to compile instead of leaving a condition that selects nothing.
 */
public final class ConstantParameters {
    private final @Untainted String prefix;
    private final Map<String, Enum<?>> constants = new LinkedHashMap<>();
    private final Map<String, String> values;

    /**
     * Binds these constants. The parameter of a constant is {@code prefix_SimpleNameOfItsEnum_CONSTANT}.
     *
     * @param prefix the start of every parameter name, a name of its own
     * @param constants the constants, of enums whose simple names differ
     * @throws IllegalArgumentException if the prefix is no name, or two constants would have one parameter name
     */
    public ConstantParameters(@Untainted String prefix, Collection<? extends @Untainted Enum<?>> constants) {
        this.prefix = Statements.requireColumn(prefix);
        Map<String, String> stored = new LinkedHashMap<>();
        for (@Untainted Enum<?> constant : constants) {
            String name = name(constant);
            Enum<?> other = this.constants.put(name, constant);
            if (other != null && other != constant) {
                throw new IllegalArgumentException("Two constants have the parameter " + name + ": of " + other.getDeclaringClass().getName() + " and of "
                        + constant.getDeclaringClass().getName() + ".");
            }
            stored.put(name, constant.name());
        }
        this.values = Map.copyOf(stored);
    }

    /**
     * The parameters of the constants, separated by commas, for a comparison or an {@code IN} list.
     *
     * @param named the constants
     * @return the placeholders
     * @throws IllegalArgumentException if a constant is not one of those bound
     */
    public @Untainted String of(@Untainted Enum<?>... named) {
        StringJoiner placeholders = new StringJoiner(", ");
        for (@Untainted Enum<?> constant : named) {
            placeholders.add(placeholder(constant));
        }
        return placeholders.toString();
    }

    /**
     * A client each of whose statements has every constant bound. A statement that names none is not changed by them; its own parameters are named ones.
     *
     * @param jdbc the client of the store
     * @return the binding client
     */
    public JdbcClient binding(JdbcClient jdbc) {
        return (@Untainted String sql) -> jdbc.sql(sql).params(values);
    }

    private @Untainted String placeholder(@Untainted Enum<?> constant) {
        String name = name(constant);
        if (constants.get(name) != constant) {
            throw new IllegalArgumentException("Not a bound constant: " + constant.getDeclaringClass().getName() + "." + constant.name());
        }
        return ":" + name;
    }

    private @Untainted String name(@Untainted Enum<?> constant) {
        return prefix + "_" + constant.getDeclaringClass().getSimpleName() + "_" + constant.name();
    }
}
