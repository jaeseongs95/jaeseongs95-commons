// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceUtils;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * One row written by its key, atomically: inserted when no row has the key, updated (or left as it is) when one has, also when another transaction writes the same key at the
 * same moment. Where the product has one statement for it ({@link io.github.jaeseongs95.commons.database.syntax.SqlDialect#insertOnConflict}, PostgreSQL) that statement is run.
 * Elsewhere the row is inserted under a savepoint, and when the insert meets a unique key the transaction goes back to the savepoint and updates the row of the key. A conflict
 * on another unique key is thrown as it is. The statements and their parameters are built together, so the order of the placeholders is never written by hand.
 *
 * <p>Every write runs on the caller's {@link JdbcTemplate}, in a transaction of Spring's on its data source, and fails with what the template's exception translator makes of
 * the failure (a {@code DuplicateKeyException} of Spring's own, or a {@link DatabaseException} with the translator of the store). Where the database chooses this transaction
 * as the victim of a deadlock (MySQL and MariaDB, three or more first writes of one key of which the first rolls back), the call fails with that conflict and the transaction
 * is run again by its owner.
 */
public final class SqlMerge {
    /** What {@link SqlMerge#insertAllIfAbsent} did with one row. */
    public enum RowOutcome {
        /** This call inserted the row. */
        WRITTEN,
        /** A row of the key was there. */
        SKIPPED,
        /** The driver ran the statement of the row without a count (a JDBC batch may), so one of the two is the case. */
        UNKNOWN
    }

    private final SqlTarget target;
    private final @Untainted String table;
    private final List<@Untainted String> keyColumns = new ArrayList<>();
    private final List<Object> keyValues = new ArrayList<>();
    private final List<@Untainted String> valueColumns = new ArrayList<>();
    private final List<@Nullable Object> values = new ArrayList<>();
    private final List<@Untainted String> insertColumns = new ArrayList<>();
    private final List<@Nullable Object> insertValues = new ArrayList<>();
    private final List<@Untainted String> countedColumns = new ArrayList<>();
    private final List<Long> countedValues = new ArrayList<>();

    private SqlMerge(SqlTarget target, @Untainted String table) {
        this.target = target;
        this.table = table;
    }

    /**
     * Starts a merge targeting {@code table}.
     *
     * @param target the database the statements are for
     * @param table the table, with or without its schema
     * @return a new merge builder
     * @throws IllegalArgumentException if {@code table} is not a table name
     */
    public static SqlMerge into(SqlTarget target, @Untainted String table) {
        return new SqlMerge(target, Statements.requireTable(table));
    }

    /**
     * A column of the key the row is found by.
     *
     * @param column the key column name
     * @param value the non-null key value
     * @return this builder
     * @throws IllegalArgumentException if {@code column} is not a column name or is already named, or {@code value} is {@code null}
     */
    public SqlMerge key(@Untainted String column, @Nullable Object value) {
        @Untainted String validColumn = newColumn(column);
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
     * @throws IllegalArgumentException if {@code column} is not a column name or is already named
     */
    public SqlMerge set(@Untainted String column, @Nullable Object value) {
        valueColumns.add(newColumn(column));
        values.add(value);
        return this;
    }

    /**
     * A column that is written when the row is inserted and left as it is when the row exists.
     *
     * @param column the column name
     * @param value the column value, or {@code null}
     * @return this builder
     * @throws IllegalArgumentException if {@code column} is not a column name or is already named
     */
    public SqlMerge insertOnly(@Untainted String column, @Nullable Object value) {
        insertColumns.add(newColumn(column));
        insertValues.add(value);
        return this;
    }

    /**
     * A number column that counts the writes of the row: {@code initial} when the row is inserted, one more each time an {@link #upsert} meets the row.
     *
     * @param column the column name
     * @param initial the value of a new row
     * @return this builder
     * @throws IllegalArgumentException if {@code column} is not a column name or is already named
     */
    public SqlMerge increment(@Untainted String column, long initial) {
        countedColumns.add(newColumn(column));
        countedValues.add(initial);
        return this;
    }

    /**
     * The row is written: updated when its key exists, inserted when it does not; the changed rows (1 unless the row exists and there is nothing to update). {@code bind} makes the
     * parameters database values (a store converts its enums and times there).
     *
     * @param template the template of the store, whose data source has the caller's transaction
     * @param bind parameter binder applied to each parameter array
     * @return the number of changed rows
     * @throws IllegalStateException if no key columns have been configured, or there is no transaction
     * @throws DataAccessException the failure of a statement as the template translates it, a duplicate key for a conflict on another unique key
     */
    public int upsert(JdbcTemplate template, UnaryOperator<@Nullable Object[]> bind) {
        requireKeys();
        List<@Untainted String> replaced = valueColumns;
        boolean updates = !replaced.isEmpty() || !countedColumns.isEmpty();
        return write(template, bind, replaced, countedColumns, jdbc -> {
            if (updates && run(jdbc, updateSql(), updateParams(), bind) > 0) {
                return 1;
            }
            // Not updated: nothing to update, no row of the key, or a driver that counts changed rows only (useAffectedRows) and this row did not change.
            return exists(jdbc, bind) ? updates ? 1 : 0 : -1;
        });
    }

    /**
     * The row is inserted when its key does not exist. {@code bind} as in {@link #upsert}.
     *
     * @param template the template of the store, whose data source has the caller's transaction
     * @param bind parameter binder applied to each parameter array
     * @return {@code true} for the caller that wrote the row, {@code false} when it was there
     * @throws IllegalStateException if no key columns have been configured, or there is no transaction
     * @throws DataAccessException as {@link #upsert}
     */
    public boolean insertIfAbsent(JdbcTemplate template, UnaryOperator<@Nullable Object[]> bind) {
        requireKeys();
        return write(template, bind, List.of(), List.of(), jdbc -> exists(jdbc, bind) ? 0 : -1) > 0;
    }

    /**
     * {@link #insertIfAbsent} of many rows of one shape (the same target, table and columns): one JDBC batch where the product has one statement for the write, else one row
     * after the other, each under its own savepoint.
     *
     * @param template the template of the store, whose data source has the caller's transaction
     * @param rows the rows
     * @param bind parameter binder applied to each parameter array
     * @return what was done with each row, in the order of the rows
     * @throws IllegalArgumentException if the rows differ in shape
     * @throws IllegalStateException if a row has no key columns, or there is no transaction
     * @throws DataAccessException as {@link #upsert}
     */
    public static List<RowOutcome> insertAllIfAbsent(JdbcTemplate template, List<SqlMerge> rows, UnaryOperator<@Nullable Object[]> bind) {
        if (rows.isEmpty()) {
            return List.of();
        }
        SqlMerge first = rows.getFirst();
        first.requireKeys();
        for (SqlMerge row : rows) {
            row.requireShapeOf(first);
        }
        Optional<@Untainted String> oneStatement = first.target.dialect().insertOnConflict(first.table, first.insertedColumns(), first.keyColumns, List.of(), List.of());
        if (oneStatement.isEmpty()) {
            return rows.stream().map(row -> row.insertIfAbsent(template, bind) ? RowOutcome.WRITTEN : RowOutcome.SKIPPED).toList();
        }
        Statements.requireTransaction(dataSource(template));
        List<@Nullable Object[]> parameters = rows.stream().map(row -> bind.apply(row.insertParams())).toList();
        int[] counts = template.batchUpdate(oneStatement.get(), parameters);
        return Arrays.stream(counts).mapToObj(count -> switch (count) {
            case 0 -> RowOutcome.SKIPPED;
            case 1 -> RowOutcome.WRITTEN;
            default -> RowOutcome.UNKNOWN;
        }).toList();
    }

    private void requireShapeOf(SqlMerge first) {
        if (target.dialect() != first.target.dialect() || !table.equals(first.table) || !keyColumns.equals(first.keyColumns) || !valueColumns.equals(first.valueColumns)
                || !insertColumns.equals(first.insertColumns) || !countedColumns.equals(first.countedColumns)) {
            throw new IllegalArgumentException("The rows of one batch name the same table and the same columns.");
        }
    }

    private static DataSource dataSource(JdbcTemplate template) {
        return Objects.requireNonNull(template.getDataSource(), "The template has no data source.");
    }

    /**
     * The one statement of the product, or the insert under a savepoint. {@code onDuplicate} answers the changed rows when the insert met a unique key, or -1 when it was not
     * the key's.
     */
    private int write(JdbcTemplate template, UnaryOperator<@Nullable Object[]> bind, List<@Untainted String> replaced, List<@Untainted String> counted,
            ToIntFunction<JdbcClient> onDuplicate) {
        DataSource dataSource = dataSource(template);
        Statements.requireTransaction(dataSource);
        JdbcClient jdbc = JdbcClient.create(template);
        Optional<@Untainted String> oneStatement = target.dialect().insertOnConflict(table, insertedColumns(), keyColumns, replaced, counted);
        if (oneStatement.isPresent()) {
            return run(jdbc, oneStatement.get(), insertParams(), bind);
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            Savepoint before = connection.setSavepoint();
            try {
                int inserted = run(jdbc, insertSql(), insertParams(), bind);
                release(connection, before);
                return inserted;
            } catch (DataAccessException duplicate) {
                if (!isDuplicateKey(duplicate)) {
                    throw duplicate;
                }
                try {
                    connection.rollback(before);
                    release(connection, before);
                } catch (SQLException rollbackFailed) {
                    duplicate.addSuppressed(rollbackFailed);
                    throw duplicate;
                }
                int changed = onDuplicate.applyAsInt(jdbc);
                if (changed < 0) {
                    throw duplicate;
                }
                return changed;
            }
        } catch (SQLException failure) {
            DataAccessException translated = template.getExceptionTranslator().translate("savepoint", null, failure);
            throw translated != null ? translated : new UncategorizedSQLException("savepoint", null, failure);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** A unique key was met, as Spring's translators say it or as the store's does. */
    private static boolean isDuplicateKey(DataAccessException failure) {
        return failure instanceof DuplicateKeyException || failure instanceof DatabaseException store && store.code() == DatabaseFailure.STORE_UNIQUE_VIOLATION;
    }

    private void release(Connection connection, Savepoint savepoint) throws SQLException {
        if (target.dialect().releasesSavepoints()) {
            connection.releaseSavepoint(savepoint);
        }
    }

    private static int run(JdbcClient jdbc, @Untainted String sql, @Nullable Object[] params, UnaryOperator<@Nullable Object[]> bind) {
        return jdbc.sql(sql).params(Arrays.asList(bind.apply(params))).update();
    }

    /** A locking read: it sees a row another transaction has just committed, also where a plain read of this transaction would not (InnoDB, repeatable read). */
    private boolean exists(JdbcClient jdbc, UnaryOperator<@Nullable Object[]> bind) {
        @Nullable Object[] keys = keyValues.toArray(new @Nullable Object[0]);
        @Untainted String query = target.dialect().lockedSelect(joined(keyColumns), table, "WHERE " + keyCondition());
        return !jdbc.sql(query).params(Arrays.asList(bind.apply(keys))).query((_, _) -> Boolean.TRUE).list().isEmpty();
    }

    /**
     * Sets the value columns of the row of the key and counts up its {@link #increment} columns.
     *
     * @return the {@code UPDATE} SQL statement
     * @throws IllegalStateException if no key columns, or neither value nor increment columns, have been configured
     */
    public @Untainted String updateSql() {
        requireKeys();
        requireValues();
        StringJoiner changes = new StringJoiner(", ");
        for (@Untainted String column : valueColumns) {
            changes.add(column + " = ?");
        }
        for (@Untainted String column : countedColumns) {
            changes.add(column + " = " + column + " + 1");
        }
        return "UPDATE " + table + " SET " + changes + " WHERE " + keyCondition();
    }

    /**
     * The parameters of {@link #updateSql()}: the values, then the key.
     *
     * @return the parameter array for {@link #updateSql()}
     * @throws IllegalStateException as {@link #updateSql()}
     */
    public @Nullable Object[] updateParams() {
        requireKeys();
        requireValues();
        List<@Nullable Object> params = new ArrayList<>(values);
        params.addAll(keyValues);
        return params.toArray(new @Nullable Object[0]);
    }

    /**
     * Writes the row: the key, the values, the columns of the insert alone, then the increment columns.
     *
     * @return the {@code INSERT} SQL statement
     * @throws IllegalStateException if no key columns have been configured
     */
    public @Untainted String insertSql() {
        requireKeys();
        List<@Untainted String> columns = insertedColumns();
        return "INSERT INTO " + table + " (" + joined(columns) + ") VALUES (" + String.join(", ", Collections.nCopies(columns.size(), "?")) + ")";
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
        params.addAll(countedValues);
        return params.toArray(new @Nullable Object[0]);
    }

    private List<@Untainted String> insertedColumns() {
        List<@Untainted String> columns = new ArrayList<>(keyColumns);
        columns.addAll(valueColumns);
        columns.addAll(insertColumns);
        columns.addAll(countedColumns);
        return columns;
    }

    private static @Untainted String joined(List<@Untainted String> columns) {
        StringJoiner list = new StringJoiner(", ");
        for (@Untainted String column : columns) {
            list.add(column);
        }
        return list.toString();
    }

    private @Untainted String newColumn(@Nullable @Untainted String column) {
        @Untainted String valid = Statements.requireColumn(column);
        if (insertedColumns().stream().anyMatch(valid::equalsIgnoreCase)) {
            throw new IllegalArgumentException("The column " + valid + " is named twice.");
        }
        return valid;
    }

    private void requireKeys() {
        if (keyColumns.isEmpty()) {
            throw new IllegalStateException("At least one key column is required.");
        }
    }

    private void requireValues() {
        if (valueColumns.isEmpty() && countedColumns.isEmpty()) {
            throw new IllegalStateException("At least one value column is required for UPDATE.");
        }
    }

    private @Untainted String keyCondition() {
        StringJoiner condition = new StringJoiner(" AND ");
        for (@Untainted String column : keyColumns) {
            condition.add(column + " = ?");
        }
        return condition.toString();
    }
}
