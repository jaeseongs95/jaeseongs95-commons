// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Connection;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * What a statement built as text asks of its names and of its caller. A name cannot be a bound parameter, so a class that takes table or column names from its caller checks
 * them here before it puts them in a statement.
 */
public final class Statements {
    private static final String NAME = "[A-Za-z_][A-Za-z0-9_]*";
    private static final Pattern COLUMN = Pattern.compile(NAME);
    private static final Pattern TABLE = Pattern.compile("(?:" + NAME + "\\.)?" + NAME);

    private Statements() {
    }

    /**
     * A plain column name: letters, digits and underscores, not starting with a digit.
     *
     * @param column the name
     * @return the name
     * @throws IllegalArgumentException if it is no column name
     */
    public static @Untainted String requireColumn(@Nullable @Untainted String column) {
        if (column == null || !COLUMN.matcher(column).matches()) {
            throw new IllegalArgumentException("Not a column name: " + column);
        }
        return column;
    }

    /** A column, alone or after its table or alias. */
    static @Untainted String requireQualifiedColumn(@Nullable @Untainted String column) {
        if (column == null || !TABLE.matcher(column).matches()) {
            throw new IllegalArgumentException("Not a column name, with or without its table: " + column);
        }
        return column;
    }

    /**
     * A plain table name, alone or after its schema.
     *
     * @param table the name
     * @return the name
     * @throws IllegalArgumentException if it is no table name
     */
    public static @Untainted String requireTable(@Nullable @Untainted String table) {
        if (table == null || !TABLE.matcher(table).matches()) {
            throw new IllegalArgumentException("Not a table name, with or without its schema: " + table);
        }
        return table;
    }

    /** A transaction of Spring's on this data source: without one a lock would end with its statement and a write on a pool without auto-commit would be lost. */
    static void requireTransaction(DataSource dataSource) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            if (!TransactionSynchronizationManager.isActualTransactionActive() || !DataSourceUtils.isConnectionTransactional(connection, dataSource)) {
                throw new IllegalStateException("A transaction on the data source is required.");
            }
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
