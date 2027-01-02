// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.SqlMerge;
import io.github.jaeseongs95.commons.database.Statements;

/**
 * The receipts of calls that are made at most once: a row, keyed by its author and key, is reserved without a response in the transaction of the call, and the response is
 * written into it once. The application owns the table; the names are checked when the object is made and every value is bound. A statement joins the caller's transaction
 * and fails with what the template's exception translator makes of the failure.
 */
public final class ReceiptRows {
    /**
     * The table of the receipts.
     *
     * @param name the table, with or without its schema
     * @param author who made the call
     * @param key the key of the call, unique for its author
     * @param response the response, null until the call finished
     */
    public record Table(String name, String author, String key, String response) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Table {
            Statements.requireTable(name);
            List.of(author, key, response).forEach(Statements::requireColumn);
        }
    }

    /**
     * A reserved receipt and its response, for {@link ReceiptRows#finishAll}.
     *
     * @param author who made the call
     * @param key the key of the call
     * @param response its response
     */
    public record Finished(String author, String key, String response) {
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate template;
    private final ConnectedDialect dialect;
    private final Table table;

    /**
     * Creates the statements of one table.
     *
     * @param jdbc the client of the application's store
     * @param template the template of the same data source
     * @param dialect the dialect of its database
     * @param table the table
     */
    public ReceiptRows(JdbcClient jdbc, JdbcTemplate template, ConnectedDialect dialect, Table table) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.template = Objects.requireNonNull(template, "template");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.table = Objects.requireNonNull(table, "table");
    }

    /**
     * The receipt of the author and key. A database that compares without case may answer another spelling; the caller compares.
     *
     * @param <R> type of a receipt
     * @param author who made the call
     * @param key the key of the call
     * @param columns the columns to read
     * @param mapper makes a receipt of them
     * @return the receipt, or empty when there is none
     * @throws IllegalArgumentException if no column, or no column name, is given
     */
    public <R> Optional<R> find(String author, String key, List<String> columns, RowMapper<R> mapper) {
        return jdbc.sql("SELECT " + StoreSql.columnList(columns) + " FROM " + table.name() + " WHERE " + table.author() + " = ? AND " + table.key() + " = ?")
                .params(author, key).query(mapper).optional();
    }

    /**
     * Inserts a receipt unless its author has one under its key, as {@link SqlMerge#insertIfAbsent}: a reservation by a transaction still open is waited for, and the
     * transaction stays usable whatever the answer.
     *
     * @param columns the row, as database values, the author and the key column among them
     * @return {@code true} when this call inserted it
     * @throws IllegalArgumentException if the author or the key is missing, or a name is no column name
     * @throws IllegalStateException if there is no transaction
     */
    public boolean reserve(Map<String, Object> columns) {
        Object author = columns.get(table.author());
        Object key = columns.get(table.key());
        if (author == null || key == null) {
            throw new IllegalArgumentException("A receipt names " + table.author() + " and " + table.key() + ".");
        }
        SqlMerge merge = SqlMerge.into(dialect, table.name()).key(table.author(), author).key(table.key(), key);
        columns.forEach((column, value) -> {
            if (!column.equals(table.author()) && !column.equals(table.key())) {
                merge.insertOnly(column, value);
            }
        });
        return merge.insertIfAbsent(template, UnaryOperator.identity());
    }

    /**
     * Writes the response of a reserved receipt, once.
     *
     * @param author who made the call
     * @param key the key of the call
     * @param response its response
     * @return {@code false} when there is no such receipt or it has a response
     */
    public boolean finish(String author, String key, String response) {
        return jdbc.sql(finishSql()).params(response, author, key).update() == 1;
    }

    /**
     * {@link #finish} of many receipts in one JDBC batch.
     *
     * @param items the receipts
     * @return the position of the first item whose update did not count exactly one row (a driver that gives no count is not taken as one), or -1 when all did
     */
    public int finishAll(List<Finished> items) {
        if (items.isEmpty()) {
            return -1;
        }
        int[] counts = template.batchUpdate(finishSql(), items, items.size(), (statement, item) -> {
            statement.setString(1, item.response());
            statement.setString(2, item.author());
            statement.setString(3, item.key());
        })[0];
        for (int i = 0; i < items.size(); i++) {
            if (i >= counts.length || counts[i] != 1) {
                return i;
            }
        }
        return -1;
    }

    private String finishSql() {
        return "UPDATE " + table.name() + " SET " + table.response() + " = ? WHERE " + table.author() + " = ? AND " + table.key() + " = ? AND " + table.response()
                + " IS NULL";
    }
}
