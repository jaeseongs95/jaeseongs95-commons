// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database.store;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.InLists;
import io.github.jaeseongs95.commons.database.Statements;
import io.github.jaeseongs95.commons.spring.database.UtcTimestampColumns;

/**
 * Rows that are used once before they expire (a one-time code, a pending consent, an authorization handoff): a row is open while its open column is null and its expiry is
 * later than now. Spending it is one conditional {@code UPDATE}, so of two calls at once one wins. The application owns the table and inserts and reads its rows; the names
 * are checked when the object is made and every value is bound. A statement joins the caller's transaction and fails with Spring's exceptions.
 */
public final class SingleUseRows {
    /**
     * The table and the columns the statements name.
     *
     * @param name the table, with or without its schema
     * @param keyColumn the column a row is found by, unique in the table
     * @param openColumn the column that is null while the row was not used
     * @param expiresColumn the expiry of the row, a {@code TIMESTAMP} of UTC fields
     */
    public record Table(@Untainted String name, @Untainted String keyColumn, @Untainted String openColumn, @Untainted String expiresColumn) {
        /**
         * Checks the names.
         *
         * @throws IllegalArgumentException if one is no table or column name
         */
        public Table {
            Statements.requireTable(name);
            Statements.requireColumn(keyColumn);
            Statements.requireColumn(openColumn);
            Statements.requireColumn(expiresColumn);
        }
    }

    private final JdbcClient jdbc;
    private final ConnectedDialect dialect;
    private final UtcTimestampColumns columns;
    private final Table table;

    /**
     * Creates the statements of one table.
     *
     * @param jdbc the client of the application's store
     * @param dialect the dialect of its database
     * @param columns the conversion of its timestamp columns
     * @param table the table
     */
    public SingleUseRows(JdbcClient jdbc, ConnectedDialect dialect, UtcTimestampColumns columns, Table table) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.dialect = Objects.requireNonNull(dialect, "dialect");
        this.columns = Objects.requireNonNull(columns, "columns");
        this.table = Objects.requireNonNull(table, "table");
    }

    /**
     * Uses the row of the key, when it is open, not expired at {@code now} (an expiry equal to {@code now} has passed) and has the values of {@code match}.
     *
     * @param key the key of the row
     * @param now the time of the call
     * @param match further columns the row must equal; an {@link Instant} is bound as the UTC fields
     * @param written the columns the use writes, the open column among them; an {@link Instant} is bound as the UTC fields
     * @return {@code true} for the one call that used the row, {@code false} when no row was changed
     * @throws IllegalArgumentException if {@code written} does not write the open column, or a name is no column name
     */
    public boolean spend(Object key, Instant now, Map<@Untainted String, Object> match, Map<@Untainted String, Object> written) {
        Objects.requireNonNull(key, "key");
        if (!written.containsKey(table.openColumn())) {
            throw new IllegalArgumentException("The use of a row writes its open column " + table.openColumn() + ", else the row stays open.");
        }
        List<Object> parameters = new ArrayList<>();
        StringBuilder statement = new StringBuilder("UPDATE ").append(table.name()).append(" SET ").append(assignments(written, parameters));
        statement.append(" WHERE ").append(table.keyColumn()).append(" = ? AND ").append(table.openColumn()).append(" IS NULL AND ").append(table.expiresColumn()).append(" > ?");
        parameters.add(key);
        parameters.add(columns.column(now));
        statement.append(StoreSql.match(parameters, match, columns));
        return jdbc.sql(statement.toString()).params(parameters).update() == 1;
    }

    /** The list of the {@code SET} clause; adds the value of each entry to the parameters. */
    private @Untainted String assignments(Map<@Untainted String, Object> written, List<Object> parameters) {
        StringBuilder assignments = new StringBuilder();
        written.forEach((column, value) -> {
            assignments.append(assignments.isEmpty() ? "" : ", ").append(Statements.requireColumn(column)).append(" = ?");
            parameters.add(StoreSql.bound(columns, Objects.requireNonNull(value, column)));
        });
        return assignments.toString();
    }

    /**
     * Ends every row that is open and not expired: its expiry becomes {@code now}.
     *
     * @param now the time of the call
     * @return the number of rows ended
     */
    public int expireOpen(Instant now) {
        LocalDateTime at = columns.column(now);
        return jdbc.sql("UPDATE " + table.name() + " SET " + table.expiresColumn() + " = ? WHERE " + table.openColumn() + " IS NULL AND " + table.expiresColumn() + " > ?")
                .params(at, at).update();
    }

    /**
     * Deletes at most {@code batch} rows that expired before {@code cutoff}, the earliest expiry first.
     *
     * @param cutoff rows with an expiry before it are deleted
     * @param batch the most rows; nothing is done when it is 0 or less
     * @return the number of rows deleted
     */
    public int pruneExpired(Instant cutoff, int batch) {
        return prune(table.expiresColumn() + " < ?", cutoff, batch);
    }

    /**
     * Deletes at most {@code batch} rows that were used, or have expired at {@code now}, the earliest expiry first.
     *
     * @param now the time of the call
     * @param batch the most rows; nothing is done when it is 0 or less
     * @return the number of rows deleted
     */
    public int pruneExpiredOrSpent(Instant now, int batch) {
        return prune(table.openColumn() + " IS NOT NULL OR " + table.expiresColumn() + " <= ?", now, batch);
    }

    /** The keys are read without locks, then deleted by key: no row that meets the condition can stop meeting it. */
    private int prune(@Untainted String condition, Instant time, int batch) {
        if (batch <= 0) {
            return 0;
        }
        String select = "SELECT " + table.keyColumn() + " FROM " + table.name() + " WHERE " + condition + " ORDER BY " + table.expiresColumn() + " ASC, " + table.keyColumn() + " ASC";
        List<Object> keys = jdbc.sql(dialect.applyLimit(select, "?")).params(columns.column(time), batch)
                .query((row, _) -> Objects.requireNonNull(row.getObject(1))).list();
        int deleted = 0;
        for (List<Object> chunk : InLists.DEFAULT.chunks(keys)) {
            deleted += jdbc.sql("DELETE FROM " + table.name() + " WHERE " + table.keyColumn() + " IN (:keys)").param("keys", chunk).update();
        }
        return deleted;
    }
}
