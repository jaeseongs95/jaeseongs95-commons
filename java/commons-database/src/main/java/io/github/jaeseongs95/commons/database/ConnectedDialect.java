// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.DatabaseMetaData;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.data.jdbc.core.dialect.DialectResolver;
import org.springframework.data.jdbc.core.dialect.JdbcDialect;
import org.springframework.data.jdbc.core.dialect.JdbcMariaDbDialect;
import org.springframework.data.jdbc.core.dialect.JdbcMySqlDialect;
import org.springframework.data.relational.core.sql.IdentifierProcessing;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;

import io.github.jaeseongs95.commons.database.mariadb.MariaDbDialect;
import io.github.jaeseongs95.commons.database.mysql.MySqlDialect;
import io.github.jaeseongs95.commons.database.query.CommonSql;
import io.github.jaeseongs95.commons.database.query.CompiledQuery;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * The dialect of the actual database, resolved on first use. The hand-written SQL takes its spellings here, and Spring Data JDBC is given the same {@link #dialect()} object
 * for the queries it renders.
 */
public class ConnectedDialect implements RowLocks, SqlTarget {
    private final DataSource dataSource;
    private final ColumnTypeOverrides columnTypeOverrides;
    private record Resolved(DatabaseProduct product, SqlDialect dialect, ColumnTypes columnTypes) {
    }

    private final AtomicReference<@Nullable Resolved> resolved = new AtomicReference<>();

    /**
     * Creates a lazily resolved dialect backed by {@code dataSource} with default built-in
     * {@link ColumnTypes}.
     *
     * @param dataSource the data source whose product and dialect will be inspected on first use
     */
    public ConnectedDialect(DataSource dataSource) {
        this(dataSource, ColumnTypeOverrides.EMPTY);
    }

    /**
     * Creates a lazily resolved dialect backed by {@code dataSource} applying
     * {@code columnTypeOverrides} to {@link #columnTypes()}.
     *
     * @param dataSource the data source whose product and dialect will be inspected on first use
     * @param columnTypeOverrides validated column type overrides (use
     *     {@link ColumnTypeOverrides#EMPTY} for defaults)
     * @throws NullPointerException if either argument is {@code null}
     */
    public ConnectedDialect(DataSource dataSource, ColumnTypeOverrides columnTypeOverrides) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.columnTypeOverrides = Objects.requireNonNull(columnTypeOverrides, "columnTypeOverrides");
    }

    /**
     * The one dialect of the database; every call answers the same object.
     *
     * @return the resolved {@link SqlDialect}
     */
    @Override
    public SqlDialect dialect() {
        return resolved().dialect();
    }

    /**
     * The column type spellings of the connected database product with any configured
     * {@link ColumnTypeOverrides} applied.
     *
     * @return the connected product's effective {@link ColumnTypes}
     */
    @Override
    public ColumnTypes columnTypes() {
        return resolved().columnTypes();
    }

    @Override
    public Optional<String> overrideKey() {
        return product().overrideKey();
    }

    /**
     * The DDL and scalar function syntax of the connected database product.
     *
     * @return the connected product's {@link DdlSyntax}
     */
    @Override
    public DdlSyntax ddl() {
        return product().ddl();
    }

    private Resolved resolved() {
        Resolved known = resolved.get();
        if (known != null) {
            return known;
        }
        // No lock: a wait here could hold back the thread whose transaction has the pool's only connection. Calls that ask at the same time each look, and all take the first answer.
        resolved.compareAndSet(null, resolve());
        return Objects.requireNonNull(resolved.get());
    }

    private Resolved resolve() {
        DatabaseProduct product;
        try {
            product = DatabaseProduct.ofProductName(JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName));
        } catch (MetaDataAccessException failure) {
            throw new DatabaseException(DatabaseFailure.STORE_UNREACHABLE, "Could not inspect database product", failure);
        }
        SqlDialect dialect = switch (product) {
            case MARIADB -> new MariaDbDialect(identifierProcessing(product, JdbcMariaDbDialect.class));
            case MYSQL -> new MySqlDialect(identifierProcessing(product, JdbcMySqlDialect.class));
            case H2, POSTGRESQL, ORACLE, DB2, SQLSERVER -> product.dialect();
        };
        ColumnTypes types = columnTypeOverrides.applyTo(product.name(), product.columnTypes());
        return new Resolved(product, dialect, types);
    }

    /**
     * How the connected MariaDB or MySQL server quotes identifiers, which depends on its settings. Spring Data JDBC reads that from the connection when it resolves its dialect, so its
     * answer is taken rather than its rule copied; a dialect of another product than {@code expected} is refused.
     */
    private IdentifierProcessing identifierProcessing(DatabaseProduct product, Class<? extends JdbcDialect> expected) {
        JdbcDialect spring;
        try {
            spring = DialectResolver.getDialect(new JdbcTemplate(dataSource));
        } catch (DatabaseException refused) {
            // Also a DataAccessException: a store that is not ready keeps its own code.
            throw refused;
        } catch (DataAccessException failure) {
            throw new DatabaseException(DatabaseFailure.STORE_UNREACHABLE, "Could not inspect database dialect", failure);
        }
        if (!expected.isInstance(spring)) {
            throw new DatabaseException(DatabaseFailure.DATABASE_PRODUCT_MISMATCH, "Database " + product + " does not match Spring Data JDBC's dialect " + spring.getName());
        }
        return spring.getIdentifierProcessing();
    }

    /**
     * The product of the database.
     *
     * @return the connected {@link DatabaseProduct}
     */
    public DatabaseProduct product() {
        return resolved().product();
    }

    /**
     * The parameter is a JDBC placeholder, not the value.
     *
     * @param parameter a JDBC placeholder or integer literal for the row limit
     * @return the dialect's row-limit clause
     */
    public @Untainted String rowLimit(@Untainted String parameter) {
        return dialect().rowLimit(parameter);
    }

    /**
     * Appends the dialect's row limit to an ordered query, with the checks of {@link SqlDialect#applyLimit}.
     *
     * @param statement the fixed SQL query, with its {@code ORDER BY} and without a row limit
     * @param parameter a JDBC placeholder or integer literal for the row limit
     * @return the query with the dialect's row-limit clause appended
     * @throws IllegalArgumentException if the parameter has another shape or the query has no {@code ORDER BY}
     */
    public @Untainted String applyLimit(@Untainted String statement, @Untainted String parameter) {
        return dialect().applyLimit(statement, parameter);
    }

    /**
     * Inserts a limited SELECT into fixed SQL surrounding a subquery; all arguments are fixed SQL, and the limit is a bound parameter. It is for a batch of any rows (deleting
     * old rows in pieces), so the query needs no {@code ORDER BY}; a limit whose rows matter is {@link #applyLimit}.
     *
     * @param prefix fixed SQL preceding the limited subquery
     * @param select fixed SQL {@code SELECT} statement to limit
     * @param suffix fixed SQL following the limited subquery
     * @return the assembled SQL statement
     */
    public @Untainted String limitedSubquery(@Untainted String prefix, @Untainted String select, @Untainted String suffix) {
        return prefix + dialect().anyRowsLimit(select, "?") + suffix;
    }

    @Override
    public @Untainted String lockedSelect(@Untainted String columns, @Untainted String table, @Untainted String rest) {
        return dialect().lockedSelect(columns, table, rest);
    }

    /**
     * The expression of one part of a {@code TIMESTAMP} column, a whole number; the column is fixed SQL.
     *
     * @param field the timestamp field to extract
     * @param column the fixed SQL timestamp column expression
     * @return the dialect's time-field extraction expression
     */
    public @Untainted String timeField(SqlDialect.TimeField field, @Untainted String column) {
        return dialect().timeField(field, column);
    }

    /**
     * Starts a short-lived statement from fixed SQL.
     *
     * @param sql the initial fixed SQL fragment
     * @return a new {@link SqlStatement} builder
     */
    public SqlStatement query(@Untainted String sql) {
        return new SqlStatement(this, sql);
    }

    /**
     * Compiles a closed ANSI SQL statement for the connected database product.
     *
     * @param ansiSql the fixed closed-ANSI SQL statement to compile
     * @return the compiled target SQL and ordered named-parameter binding list
     * @throws NullPointerException if {@code ansiSql} is {@code null}
     * @throws IllegalArgumentException if {@code ansiSql} is empty, malformed, exceeds maximum
     *     nesting depth, or uses disallowed syntax or unsupported constructs
     */
    public CompiledQuery compile(@Untainted String ansiSql) {
        return CommonSql.compile(this, ansiSql);
    }

    /**
     * See {@link DdlSyntax#identityRestart}; all arguments are names the caller quoted.
     *
     * @param table the fixed SQL table name
     * @param column the fixed SQL identity column name
     * @param next the next value the identity column should produce
     * @return the restart statement, or empty when the product advances automatically
     */
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, @Untainted long next) {
        return ddl().identityRestart(table, column, next);
    }

    /**
     * See {@link DdlSyntax#identityInsert}.
     *
     * @param table the fixed SQL table name
     * @param on {@code true} to allow explicit identity inserts, {@code false} to disable
     * @return the toggle statement, or empty when the product needs none
     */
    public Optional<@Untainted String> identityInsert(@Untainted String table, boolean on) {
        return ddl().identityInsert(table, on);
    }
}
