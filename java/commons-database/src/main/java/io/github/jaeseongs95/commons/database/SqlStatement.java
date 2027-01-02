// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/** A statement put together from pieces of fixed SQL; {@link ConnectedDialect#query} or {@link #SqlStatement(SqlTarget, String)} starts one. */
public final class SqlStatement {
    private final SqlTarget target;
    /** The pieces of fixed SQL in the order they were given. */
    private final List<@Untainted String> parts = new ArrayList<>();

    /**
     * Creates a statement builder targeting {@code target}.
     *
     * @param target the target database syntax bundle
     * @param base the initial fixed SQL fragment
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws IllegalArgumentException if {@code base} is {@code null}
     */
    public SqlStatement(SqlTarget target, @Untainted String base) {
        this.target = Objects.requireNonNull(target, "target");
        parts.add(requireNonNullSql(base, "base"));
    }

    /**
     * Creates a statement builder backed by a {@link ConnectedDialect}.
     *
     * @param database the connected database dialect
     * @param base the initial fixed SQL fragment
     */
    SqlStatement(ConnectedDialect database, @Untainted String base) {
        this((SqlTarget) database, base);
    }

    /**
     * Appends a parenthesized disjunction of {@code count} formatted clauses (or {@code (1 = 0)} when {@code count == 0}).
     * The fixed pattern may use {@code %1$d} for the zero-based parameter suffix.
     *
     * @param pattern fixed SQL format string
     * @param count number of disjuncts, must be {@code >= 0}
     * @return this statement builder
     * @throws IllegalArgumentException if {@code pattern} is {@code null} or {@code count < 0}
     */
    public SqlStatement orGroup(@Untainted String pattern, int count) {
        requireNonNullSql(pattern, "pattern");
        if (count < 0) {
            throw new IllegalArgumentException("count must not be negative: " + count);
        }
        parts.add("(");
        if (count == 0) {
            parts.add("1 = 0");
        }
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                parts.add(" OR ");
            }
            parts.add(String.format(Locale.ROOT, pattern, index));
        }
        parts.add(")");
        return this;
    }

    /**
     * Appends an {@code AND <condition>} clause.
     *
     * @param condition fixed SQL condition
     * @return this statement builder
     * @throws IllegalArgumentException if {@code condition} is {@code null}
     */
    public SqlStatement and(@Untainted String condition) {
        parts.add(" AND " + requireNonNullSql(condition, "condition"));
        return this;
    }

    /**
     * Appends an {@code ORDER BY <columns>} clause.
     *
     * @param columns fixed SQL column list
     * @return this statement builder
     * @throws IllegalArgumentException if {@code columns} is {@code null}
     */
    public SqlStatement orderBy(@Untainted String columns) {
        parts.add(" ORDER BY " + requireNonNullSql(columns, "columns"));
        return this;
    }

    /**
     * The statement's text. A statement is only built for a database whose dialect can be resolved.
     *
     * @return the built SQL text
     */
    public @Untainted String build() {
        target.dialect();
        StringBuilder sql = new StringBuilder();
        for (@Untainted String part : parts) {
            sql.append(part);
        }
        return sql.toString();
    }

    /**
     * Builds the statement and appends the target dialect's row-limit clause, with the checks of {@link io.github.jaeseongs95.commons.database.syntax.SqlDialect#applyLimit}.
     *
     * @param parameter fixed SQL placeholder or integer literal for the row limit
     * @return the built SQL text with its row limit
     * @throws IllegalArgumentException if {@code parameter} is {@code null} or has another shape, or the statement has no {@code ORDER BY}
     */
    public @Untainted String limit(@Untainted String parameter) {
        return target.dialect().applyLimit(build(), requireNonNullSql(parameter, "parameter"));
    }

    private static @Untainted String requireNonNullSql(@Nullable @Untainted String value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null.");
        }
        return value;
    }
}
