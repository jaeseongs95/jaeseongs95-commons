// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;

import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/** Locks of whole tables, for work that reads a table and decides what to write from all of it. A row lock ({@link RowLocks}) holds only rows that are there. */
public final class TableLocks {
    private TableLocks() {
    }

    /**
     * Keeps every other transaction from writing to {@code table} until the caller's transaction ends. Whether others can still read differs by product.
     *
     * @param dataSource the data source of the caller's transaction
     * @param table the table, with or without its schema; fixed SQL
     * @throws IllegalStateException without a transaction on the data source
     * @throws DatabaseException {@link DatabaseFailure#UNSUPPORTED_DATABASE_PRODUCT} for a product without a table lock that lasts for the transaction (MySQL and MariaDB,
     *     whose {@code LOCK TABLES} commits, and H2), or the mapped failure of the statement
     */
    public static void exclusive(DataSource dataSource, @Untainted String table) {
        Statements.requireTable(table);
        Statements.requireTransaction(dataSource);
        DatabaseProduct product = productOf(dataSource);
        Optional<@Untainted String> lock = product.dialect().lockTableExclusive(table);
        if (lock.isEmpty()) {
            throw new DatabaseException(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, product + " has no table lock that lasts for a transaction.");
        }
        JdbcTemplate template = new JdbcTemplate(dataSource);
        template.setExceptionTranslator(SqlErrors.translator(dataSource));
        template.execute(lock.get());
    }

    private static DatabaseProduct productOf(DataSource dataSource) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            return DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName());
        } catch (SQLException failure) {
            throw SqlErrors.map(failure, false);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
