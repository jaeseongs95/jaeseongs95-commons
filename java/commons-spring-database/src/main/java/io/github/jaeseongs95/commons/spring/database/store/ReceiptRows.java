// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.SqlMerge;
import io.github.jaeseongs95.commons.database.Statements;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;
import io.github.jaeseongs95.commons.spring.database.work.ReceiptStore;

/**
 * The receipts of {@code work.IdempotentCalls} in a table of the application: a row, keyed by its author and key, is reserved without a response in the transaction of the call, and
 * the response is written into it once. The names are checked when the object is made and every value is bound. A statement joins the caller's transaction and fails with what the
 * template's exception translator makes of the failure.
 */
public final class ReceiptRows implements ReceiptStore {
    /**
     * The table of the receipts.
     *
     * @param name the table, with or without its schema
     * @param author who made the call
     * @param key the key of the call, unique for its author
     * @param operation what the call does
     * @param digest the digest of what it carries
     * @param channel the way it came
     * @param response the response, a text, null until the call finished
     * @param created the {@code TIMESTAMP} at which the receipt was reserved, in UTC
     */
    public record Table(@Untainted String name, @Untainted String author, @Untainted String key, @Untainted String operation, @Untainted String digest, @Untainted String channel,
            @Untainted String response, @Untainted String created) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Table {
            Statements.requireTable(name);
            List.of(author, key, operation, digest, channel, response, created).forEach(Statements::requireColumn);
        }
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate template;
    private final ConnectedDialect dialect;
    private final UtcTimestampColumns columns;
    private final Clock clock;
    private final Table table;

    /**
     * Creates the statements of one table.
     *
     * @param jdbc the client of the application's store
     * @param template the template of the same data source
     * @param dialect the dialect of its database
     * @param columns how the time is written
     * @param clock the time of a reservation
     * @param table the table
     */
    public ReceiptRows(JdbcClient jdbc, JdbcTemplate template, ConnectedDialect dialect, UtcTimestampColumns columns, Clock clock, Table table) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.template = Objects.requireNonNull(template, "template");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.columns = Objects.requireNonNull(columns, "columns");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.table = Objects.requireNonNull(table, "table");
    }

    @Override
    public Optional<Receipt> find(String author, String key) {
        return jdbc.sql("SELECT " + String.join(", ", table.author(), table.key(), table.operation(), table.digest(), table.channel(), table.response()) + " FROM "
                + table.name() + " WHERE " + table.author() + " = ? AND " + table.key() + " = ?")
                .params(author, key)
                .query((row, _) -> new Receipt(new Call(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5)), row.getString(6)))
                .optional();
    }

    /**
     * {@inheritDoc} As {@link SqlMerge#insertIfAbsent}.
     *
     * @throws IllegalStateException if there is no transaction
     */
    @Override
    public boolean reserve(Call call) {
        return SqlMerge.into(dialect, table.name())
                .key(table.author(), call.author())
                .key(table.key(), call.key())
                .insertOnly(table.operation(), call.operation())
                .insertOnly(table.digest(), call.digest())
                .insertOnly(table.channel(), call.channel())
                .insertOnly(table.created(), columns.column(clock.instant()))
                .insertIfAbsent(template, UnaryOperator.identity());
    }

    @Override
    public boolean finish(String author, String key, String response) {
        return jdbc.sql(finishSql()).params(response, author, key).update() == 1;
    }

    /**
     * {@inheritDoc} They are sent in one JDBC batch; a driver that gives no update count for an item is taken as not having finished it.
     */
    @Override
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
