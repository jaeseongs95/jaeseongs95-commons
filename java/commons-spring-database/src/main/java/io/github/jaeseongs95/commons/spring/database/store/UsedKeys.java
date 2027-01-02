// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.SqlMerge;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/**
 * Keys that may be used once, such as the {@code jti} of a token from outside: a key is recorded in its scope until it expires, and a second use of it is refused. The table belongs to
 * the application; the scope and key columns together are a unique key of it, and rows are kept until {@link #pruneExpired} removes them.
 */
public final class UsedKeys {
    /** The rows of one JDBC batch of a prune. */
    private static final int DELETE_BATCH_SIZE = 500;

    /**
     * The table and columns of the application.
     *
     * @param name the table, with or without its schema
     * @param scopeColumn the text column of the scope
     * @param keyColumn the text column of the key
     * @param expiresColumn the {@code TIMESTAMP} column of the expiry, in UTC
     * @param createdColumn the {@code TIMESTAMP} column of the first use, in UTC
     */
    public record Table(@Untainted String name, @Untainted String scopeColumn, @Untainted String keyColumn, @Untainted String expiresColumn, @Untainted String createdColumn) {
    }

    private record Spent(String scope, String key) {
    }

    private final JdbcClient client;
    private final JdbcTemplate template;
    private final ConnectedDialect dialect;
    private final UtcTimestampColumns columns;
    private final Table table;

    /**
     * Creates the store.
     *
     * @param client reads through the data source of {@code template}
     * @param template writes; its exception translator says what a failure is
     * @param dialect the dialect of that database
     * @param columns writes the times
     * @param table the table and columns
     * @throws NullPointerException when an argument is null
     * @throws IllegalArgumentException when a name is no table or column name, or a column is named twice
     */
    public UsedKeys(JdbcClient client, JdbcTemplate template, ConnectedDialect dialect, UtcTimestampColumns columns, Table table) {
        this.client = Objects.requireNonNull(client, "client");
        this.template = Objects.requireNonNull(template, "template");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.columns = Objects.requireNonNull(columns, "columns");
        this.table = Objects.requireNonNull(table, "table");
        // The row that consume writes, built once so that a wrong name stops the start and not the first use.
        SqlMerge.into(dialect, table.name()).key(table.scopeColumn(), "").key(table.keyColumn(), "").insertOnly(table.expiresColumn(), null)
                .insertOnly(table.createdColumn(), null);
    }

    /**
     * Records the use of {@code key} in {@code scope}. A refusal leaves the transaction usable, and of transactions that use one key at the same time exactly one that commits is answered
     * {@code true}.
     *
     * @param scope what the key belongs to
     * @param key the key
     * @param expiresAt when the record may be removed: no later use of the key can be accepted after it
     * @param createdAt the time of this use
     * @return {@code true} for the first use, {@code false} when the key was used already
     * @throws NullPointerException when an argument is null
     * @throws IllegalStateException when there is no transaction on the data source
     * @throws org.springframework.dao.DataAccessException when a statement fails
     */
    public boolean consume(String scope, String key, Instant expiresAt, Instant createdAt) {
        return SqlMerge.into(dialect, table.name())
                .key(table.scopeColumn(), Objects.requireNonNull(scope, "scope"))
                .key(table.keyColumn(), Objects.requireNonNull(key, "key"))
                .insertOnly(table.expiresColumn(), columns.column(Objects.requireNonNull(expiresAt, "expiresAt")))
                .insertOnly(table.createdColumn(), columns.column(Objects.requireNonNull(createdAt, "createdAt")))
                .insertIfAbsent(template, UnaryOperator.identity());
    }

    /**
     * Whether a use of {@code key} in {@code scope} is recorded, without recording one: also of a record that has expired and was not removed yet. The answer does not claim the
     * key; only {@link #consume} decides who uses it.
     *
     * @param scope what the key belongs to
     * @param key the key
     * @return whether the key is recorded
     * @throws NullPointerException when an argument is null
     * @throws org.springframework.dao.DataAccessException when the statement fails
     */
    public boolean isUsed(String scope, String key) {
        return client.sql("SELECT COUNT(*) FROM " + table.name() + " WHERE " + table.scopeColumn() + " = :scope AND " + table.keyColumn() + " = :used_key")
                .param("scope", Objects.requireNonNull(scope, "scope"))
                .param("used_key", Objects.requireNonNull(key, "key"))
                .query(Integer.class)
                .single() > 0;
    }

    /**
     * Removes records that expired before {@code now}, the oldest first.
     *
     * @param now records with an earlier expiry are removed
     * @param batch the most records to remove in this call; nothing is done for 0 or less
     * @return the number of removed records
     * @throws NullPointerException when {@code now} is null
     * @throws org.springframework.dao.DataAccessException when a statement fails
     */
    public int pruneExpired(Instant now, int batch) {
        Objects.requireNonNull(now, "now");
        if (batch <= 0) {
            return 0;
        }
        String select = "SELECT " + table.scopeColumn() + ", " + table.keyColumn() + " FROM " + table.name() + " WHERE " + table.expiresColumn() + " < :now ORDER BY "
                + table.expiresColumn() + ", " + table.scopeColumn() + ", " + table.keyColumn();
        List<Spent> expired = client.sql(dialect.applyLimit(select, ":row_count"))
                .param("now", columns.column(now))
                .param("row_count", batch)
                .query((row, _) -> new Spent(row.getString(1), row.getString(2)))
                .list();
        if (expired.isEmpty()) {
            return 0;
        }
        String delete = "DELETE FROM " + table.name() + " WHERE " + table.scopeColumn() + " = ? AND " + table.keyColumn() + " = ?";
        int[][] counts = template.batchUpdate(delete, expired, DELETE_BATCH_SIZE, (statement, spent) -> {
            statement.setString(1, spent.scope());
            statement.setString(2, spent.key());
        });
        int removed = 0;
        for (int[] sent : counts) {
            for (int count : sent) {
                // A driver may run a statement of a batch without a count; the row was selected just before.
                removed += count == Statement.SUCCESS_NO_INFO ? 1 : count;
            }
        }
        return removed;
    }
}
