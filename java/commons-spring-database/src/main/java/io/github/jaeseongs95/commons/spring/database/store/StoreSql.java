// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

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

    /** Appends {@code AND column = ?} for each entry and adds its value to the parameters. A value is never null: {@code column = NULL} would match no row. */
    static void match(StringBuilder statement, List<Object> parameters, Map<String, Object> match, UtcTimestampColumns columns) {
        match.forEach((column, value) -> {
            statement.append(" AND ").append(Statements.requireColumn(column)).append(" = ?");
            parameters.add(bound(columns, Objects.requireNonNull(value, column)));
        });
    }

    /** The names as the list of a {@code SELECT}. */
    static String columnList(List<String> columns) {
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("At least one column is read.");
        }
        columns.forEach(Statements::requireColumn);
        return String.join(", ", columns);
    }
}
