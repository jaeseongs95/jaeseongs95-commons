// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.checkerframework.checker.tainting.qual.Untainted;

/** A statement put together from pieces of fixed SQL; {@link ConnectedDialect#query} starts one. */
public final class SqlStatement {
    private final ConnectedDialect database;
    /** The pieces of fixed SQL in the order they were given. */
    private final List<@Untainted String> parts = new ArrayList<>();

    SqlStatement(ConnectedDialect database, @Untainted String base) {
        this.database = database;
        parts.add(base);
    }

    /** The fixed pattern may use %1$d for the zero-based parameter suffix. */
    public SqlStatement orGroup(@Untainted String pattern, int count) {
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

    public SqlStatement and(@Untainted String condition) {
        parts.add(" AND " + condition);
        return this;
    }

    public SqlStatement orderBy(@Untainted String columns) {
        parts.add(" ORDER BY " + columns);
        return this;
    }

    /** The statement's text. A statement is only built for a database that can be reached and has a supported product. */
    public @Untainted String build() {
        database.dialect();
        StringBuilder sql = new StringBuilder();
        for (@Untainted String part : parts) {
            sql.append(part);
        }
        return sql.toString();
    }

    public @Untainted String limit(@Untainted String parameter) {
        return database.applyLimit(build(), parameter);
    }
}
