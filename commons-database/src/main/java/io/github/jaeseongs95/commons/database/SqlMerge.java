// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.UnaryOperator;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * An upsert in statements every DBMS has: a {@code SELECT COUNT(*)} of the key, then an {@code UPDATE ... WHERE <key>} when the row is there and an {@code INSERT} when it is not.
 * It replaces the {@code ON CONFLICT} clause (PostgreSQL's alone) and the standard {@code MERGE} (which MariaDB and MySQL do not have). The statements and their parameters are built
 * together, so the order of the placeholders is never written by hand. Whether the row is there is asked with a count, not read from the changed-rows number of the {@code UPDATE}:
 * that number is "matched" for some drivers and "changed" for others (MariaDB's {@code useAffectedRows}), and an {@code UPDATE} that changes nothing must not be taken for a missing row.
 *
 * <p>It runs inside the transaction of the service method that calls it (a use case: the reading, the checks, the UPDATE and the INSERT are one transaction). It is not atomic against a
 * writer of the same key that has not committed: of two transactions that both find no row, the second one's INSERT meets the first one's key, and the primary key or UNIQUE
 * constraint refuses it with a unique violation, which the store reports as {@code STORE_UNIQUE_VIOLATION}. That call ends with that failure: nothing runs it again, and nothing
 * catches the duplicate to go on. Two first writes of the same key at the same moment are rare, and the database keeps one row, which is what matters; this is a limit that is accepted.
 */
public final class SqlMerge {
    private final @Untainted String table;
    private final List<@Untainted String> keyColumns = new ArrayList<>();
    private final List<Object> keyValues = new ArrayList<>();
    private final List<@Untainted String> valueColumns = new ArrayList<>();
    private final List<@Nullable Object> values = new ArrayList<>();
    private final List<@Untainted String> insertColumns = new ArrayList<>();
    private final List<@Nullable Object> insertValues = new ArrayList<>();

    private SqlMerge(@Untainted String table) {
        this.table = table;
    }

    /**
     * Starts a merge targeting {@code table}.
     *
     * @param table the table, qualified by its schema
     * @return a new merge builder
     * @throws IllegalArgumentException if {@code table} is {@code null} or blank
     */
    public static SqlMerge into(@Untainted String table) {
        return new SqlMerge(requireIdentifier(table, "table"));
    }

    /**
     * A column of the key the row is found by.
     *
     * @param column the key column name
     * @param value the non-null key value
     * @return this builder
     * @throws IllegalArgumentException if {@code column} is {@code null} or blank, or {@code value} is {@code null}
     */
    public SqlMerge key(@Untainted String column, @Nullable Object value) {
        @Untainted String validColumn = requireIdentifier(column, "column");
        if (value == null) {
            throw new IllegalArgumentException("Key value for column " + validColumn + " must not be null.");
        }
        keyColumns.add(validColumn);
        keyValues.add(value);
        return this;
    }

    /**
     * A column that is written, whether the row exists or not.
     *
     * @param column the column name
     * @param value the column value, or {@code null}
     * @return this builder
     * @throws IllegalArgumentException if {@code column} is {@code null} or blank
     */
    public SqlMerge set(@Untainted String column, @Nullable Object value) {
        valueColumns.add(requireIdentifier(column, "column"));
        values.add(value);
        return this;
    }

    /**
     * A column that is written when the row is inserted and left as it is when the row exists.
     *
     * @param column the column name
     * @param value the column value, or {@code null}
     * @return this builder
     * @throws IllegalArgumentException if {@code column} is {@code null} or blank
     */
    public SqlMerge insertOnly(@Untainted String column, @Nullable Object value) {
        insertColumns.add(requireIdentifier(column, "column"));
        insertValues.add(value);
        return this;
    }

    /**
     * The row is written: updated when its key exists, inserted when it does not; the changed rows (1 unless the row exists and there is nothing to update). {@code bind} makes the
     * parameters database values (a store converts its enums and times there).
     *
     * @param jdbc the JDBC client to execute against
     * @param bind parameter binder applied to each parameter array
     * @return the number of changed rows
     * @throws IllegalStateException if no key columns have been configured
     */
    public int upsert(JdbcClient jdbc, UnaryOperator<@Nullable Object[]> bind) {
        if (!exists(jdbc, bind)) {
            return jdbc.sql(insertSql()).params(Arrays.asList(bind.apply(insertParams()))).update();
        }
        return valueColumns.isEmpty() ? 0 : jdbc.sql(updateSql()).params(Arrays.asList(bind.apply(updateParams()))).update();
    }

    /**
     * The row is inserted when its key does not exist; the changed rows are 1 for the caller that wrote it and 0 when it was there. {@code bind} as in {@link #upsert}.
     *
     * @param jdbc the JDBC client to execute against
     * @param bind parameter binder applied to each parameter array
     * @return 1 if inserted, 0 if the key already existed
     * @throws IllegalStateException if no key columns have been configured
     */
    public int insertIfAbsent(JdbcClient jdbc, UnaryOperator<@Nullable Object[]> bind) {
        return exists(jdbc, bind) ? 0 : jdbc.sql(insertSql()).params(Arrays.asList(bind.apply(insertParams()))).update();
    }

    private boolean exists(JdbcClient jdbc, UnaryOperator<@Nullable Object[]> bind) {
        @Nullable Object[] keys = keyValues.toArray(new @Nullable Object[0]);
        return jdbc.sql(existsSql()).params(Arrays.asList(bind.apply(keys))).query(Long.class).single() > 0;
    }

    /**
     * Counts the rows of the key (0 or 1). Its parameters are the key's values.
     *
     * @return the {@code SELECT COUNT(*)} SQL statement
     * @throws IllegalStateException if no key columns have been configured
     */
    public @Untainted String existsSql() {
        requireKeys();
        return "SELECT COUNT(*) FROM " + table + " WHERE " + keyCondition();
    }

    /**
     * Sets the value columns of the row of the key.
     *
     * @return the {@code UPDATE} SQL statement
     * @throws IllegalStateException if no key columns or no value columns have been configured
     */
    public @Untainted String updateSql() {
        requireKeys();
        requireValues();
        return "UPDATE " + table + " SET " + joined(valueColumns, " = ?", ", ") + " WHERE " + keyCondition();
    }

    /**
     * The parameters of {@link #updateSql()}: the values, then the key.
     *
     * @return the parameter array for {@link #updateSql()}
     * @throws IllegalStateException if no key columns or no value columns have been configured
     */
    public @Nullable Object[] updateParams() {
        requireKeys();
        requireValues();
        List<@Nullable Object> params = new ArrayList<>(values);
        params.addAll(keyValues);
        return params.toArray(new @Nullable Object[0]);
    }

    /**
     * Writes the row: the key, the values, then the columns of the insert alone.
     *
     * @return the {@code INSERT} SQL statement
     * @throws IllegalStateException if no key columns have been configured
     */
    public @Untainted String insertSql() {
        requireKeys();
        List<@Untainted String> columns = new ArrayList<>(keyColumns);
        columns.addAll(valueColumns);
        columns.addAll(insertColumns);
        return "INSERT INTO " + table + " (" + joined(columns, "", ", ") + ") VALUES (" + joined(Collections.nCopies(columns.size(), "?"), "", ", ") + ")";
    }

    /**
     * The parameters of {@link #insertSql()}.
     *
     * @return the parameter array for {@link #insertSql()}
     * @throws IllegalStateException if no key columns have been configured
     */
    public @Nullable Object[] insertParams() {
        requireKeys();
        List<@Nullable Object> params = new ArrayList<>(keyValues);
        params.addAll(values);
        params.addAll(insertValues);
        return params.toArray(new @Nullable Object[0]);
    }

    private void requireKeys() {
        if (keyColumns.isEmpty()) {
            throw new IllegalStateException("At least one key column is required.");
        }
    }

    private void requireValues() {
        if (valueColumns.isEmpty()) {
            throw new IllegalStateException("At least one value column is required for UPDATE.");
        }
    }

    private static @Untainted String requireIdentifier(@Nullable @Untainted String value, String kind) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("The " + kind + " name must not be null or blank.");
        }
        return value;
    }

    private @Untainted String keyCondition() {
        return joined(keyColumns, " = ?", " AND ");
    }

    /** The columns, each followed by {@code suffix}, with {@code separator} between them. */
    private static @Untainted String joined(List<@Untainted String> columns, @Untainted String suffix, @Untainted String separator) {
        StringBuilder text = new StringBuilder();
        for (@Untainted String column : columns) {
            text.append(text.isEmpty() ? "" : separator).append(column).append(suffix);
        }
        return text.toString();
    }
}
