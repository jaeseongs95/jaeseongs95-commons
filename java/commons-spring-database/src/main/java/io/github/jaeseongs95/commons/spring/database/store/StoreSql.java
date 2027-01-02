// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.Statements;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/** What the statements of this package share. */
final class StoreSql {
    private StoreSql() {
    }

    /** The value as it is bound: an {@link Instant} as the UTC fields of a {@code TIMESTAMP} column, anything else as it is. */
    static Object bound(UtcTimestampColumns columns, Object value) {
        return value instanceof Instant instant ? columns.column(instant) : value;
    }

    /** {@code AND column = ?} for each entry, whose value is added to the parameters. A value is never null: {@code column = NULL} would match no row. */
    static @Untainted String match(List<Object> parameters, Map<@Untainted String, Object> match, UtcTimestampColumns columns) {
        StringBuilder conditions = new StringBuilder();
        match.forEach((column, value) -> {
            conditions.append(" AND ").append(Statements.requireColumn(column)).append(" = ?");
            parameters.add(bound(columns, Objects.requireNonNull(value, column)));
        });
        return conditions.toString();
    }

    /** The names as the list of a {@code SELECT}. */
    static @Untainted String columnList(List<@Untainted String> columns) {
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("At least one column is read.");
        }
        StringBuilder list = new StringBuilder();
        columns.forEach(column -> list.append(list.isEmpty() ? "" : ", ").append(Statements.requireColumn(column)));
        return list.toString();
    }
}
