// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.sqlserver;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * SQL Server's DDL. {@code ADD} is written once, without the word COLUMN, before all the columns. {@code ON DELETE CASCADE} is preserved as written (consumers must avoid multiple
 * cascading paths from one table to another, error 1785). DDL is part of the transaction. An identity column moves past an inserted value by itself.
 *
 * <p><a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/alter-table-transact-sql">ALTER TABLE</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/relational-databases/errors-events/mssqlserver-1785-database-engine-error">error 1785</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/relational-databases/system-information-schema-views/check-constraints-transact-sql">CHECK_CONSTRAINTS</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/set-identity-insert-transact-sql">SET IDENTITY_INSERT</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/datalength-transact-sql">DATALENGTH</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/substring-transact-sql">SUBSTRING</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/charindex-transact-sql">CHARINDEX</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/t-sql/language-elements/rollback-transaction-transact-sql">ROLLBACK</a>.
 */
public final class SqlServerDdl implements DdlSyntax {
    /** Singleton instance for SQL Server DDL syntax. */
    public static final SqlServerDdl INSTANCE = new SqlServerDdl();

    private SqlServerDdl() {
    }

    @Override
    public boolean needsColumnMetadataForSetNotNull() {
        return true;
    }

    @Override
    public List<@Untainted String> addColumns(@Untainted String table, List<Column> columns) {
        return DdlSyntax.formatAddColumns(table, columns, " ADD ", "");
    }

    /**
     * A column that has a default cannot be dropped while the default's constraint exists, and the constraint of a default written without a name has a name the server made. So each
     * column is dropped after its default constraint, found in the catalog and dropped in one batch. EXECUTE takes only string literals and variables joined by +, not a function
     * call, so the statement is built in a variable first
     * (<a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/alter-table-transact-sql">ALTER TABLE, DROP COLUMN</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/relational-databases/system-catalog-views/sys-default-constraints-transact-sql">sys.default_constraints</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/language-elements/execute-transact-sql">EXECUTE a character string</a>).
     */
    @Override
    public List<@Untainted String> dropColumns(@Untainted String table, List<@Untainted String> columns, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        List<@Untainted String> statements = new ArrayList<>();
        @Untainted String tableLiteral = escapeSqlLiteral(table);
        for (@Untainted String column : columns) {
            @Untainted String columnLiteral = escapeSqlLiteral(unquoteColumn(column));
            statements.add("DECLARE @name sysname = (SELECT d.name FROM sys.default_constraints d JOIN sys.columns c ON c.object_id = d.parent_object_id "
                    + "AND c.column_id = d.parent_column_id WHERE d.parent_object_id = OBJECT_ID(N'" + tableLiteral + "') AND c.name = N'" + columnLiteral + "'); "
                    + "DECLARE @drop nvarchar(max) = N'ALTER TABLE " + tableLiteral + " DROP CONSTRAINT ' + QUOTENAME(@name); "
                    + "IF @name IS NOT NULL EXEC (@drop);");
            statements.add("ALTER TABLE " + table + " DROP COLUMN " + column);
        }
        return statements;
    }

    private static @Untainted String unquoteColumn(@Untainted String column) {
        if (column.length() >= 2) {
            if (column.startsWith("[") && column.endsWith("]")) {
                return column.substring(1, column.length() - 1).replace("]]", "]");
            }
            if (column.startsWith("\"") && column.endsWith("\"")) {
                return column.substring(1, column.length() - 1).replace("\"\"", "\"");
            }
        }
        return column;
    }

    private static @Untainted String escapeSqlLiteral(@Untainted String value) {
        return value.replace("'", "''");
    }

    /**
     * {@code ALTER COLUMN} takes the type and the nullability and nothing else: a default is a constraint of its own, which stays with the column
     * (<a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/alter-table-transact-sql">ALTER TABLE</a>). So the column's type has to be known apart from its definition.
     */
    @Override
    public List<@Untainted String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        Column current = DdlSyntax.columnNamed(table, column, currentColumns);
        if (DdlSyntax.hasNotNull(current.definition())) {
            return List.of();
        }
        if (current.type() == null) {
            throw new IllegalArgumentException("The column " + column + " of " + table + " is given without its type, which SQL Server's ALTER COLUMN needs alone");
        }
        return List.of("ALTER TABLE " + table + " ALTER COLUMN " + column + " " + current.type() + " NOT NULL");
    }

    @Override
    public @Untainted String octetLength(@Untainted String expression) {
        return "DATALENGTH(" + expression + ")";
    }

    private static void emitUtf8Text(SqlFragmentSink sink, Runnable emitExpr) {
        // Convert through NVARCHAR(MAX) -> Latin1_General_100_BIN2_UTF8 -> VARCHAR(MAX) so non-UTF-8 column/DB collations,
        // NVARCHAR columns, and unicode-encoded JDBC parameters all produce identical UTF-8 bytes and code-point indexing.
        sink.text("CAST(CAST(");
        emitExpr.run();
        sink.text(" AS NVARCHAR(MAX)) COLLATE Latin1_General_100_BIN2_UTF8 AS VARCHAR(MAX))");
    }

    @Override
    public void emitOctetLength(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("DATALENGTH(");
        emitUtf8Text(sink, emitExpr);
        sink.text(")");
    }

    @Override
    public @Untainted String substring(@Untainted String expression, @Untainted String from, @Untainted String length) {
        return "SUBSTRING(" + expression + ", " + from + ", " + length + ")";
    }

    @Override
    public void emitSubstring(SqlFragmentSink sink, Runnable emitExpr, Runnable emitFrom, Runnable emitLength) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        Objects.requireNonNull(emitFrom, "emitFrom");
        Objects.requireNonNull(emitLength, "emitLength");
        sink.text("SUBSTRING(");
        emitUtf8Text(sink, emitExpr);
        sink.text(", ");
        emitFrom.run();
        sink.text(", ");
        emitLength.run();
        sink.text(")");
    }

    @Override
    public @Untainted String position(@Untainted String sought, @Untainted String within) {
        return "CHARINDEX(" + sought + ", " + within + ")";
    }

    @Override
    public void emitPosition(SqlFragmentSink sink, Runnable emitSought, Runnable emitWithin) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitSought, "emitSought");
        Objects.requireNonNull(emitWithin, "emitWithin");
        sink.text("CHARINDEX(");
        emitUtf8Text(sink, emitSought);
        sink.text(", ");
        emitUtf8Text(sink, emitWithin);
        sink.text(")");
    }

    @Override
    public @Untainted String createIndex(IndexDefinition index) {
        return DdlSyntax.formatCreateIndex(index, false);
    }

    /** An index name belongs to its table (<a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/drop-index-transact-sql">DROP INDEX</a>). */
    @Override
    public @Untainted String dropIndex(@Untainted String schema, @Untainted String table, @Untainted String index) {
        return "DROP INDEX " + index + " ON " + schema + "." + table;
    }

    @Override
    public @Untainted String dropIndex(IndexRef index) {
        Objects.requireNonNull(index, "index");
        return index.schema() != null
                ? "DROP INDEX " + index.name() + " ON " + index.schema() + "." + index.table()
                : "DROP INDEX " + index.name() + " ON " + index.table();
    }

    @Override
    public boolean ddlCommitsImmediately() {
        return false;
    }

    @Override
    public @Untainted String checksQuery(@Untainted String schema) {
        // Upper case: a case-sensitive SQL Server collation also compares catalog names by case.
        return "SELECT tc.TABLE_NAME, tc.CONSTRAINT_NAME, cc.CHECK_CLAUSE FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS tc "
                + "JOIN INFORMATION_SCHEMA.CHECK_CONSTRAINTS cc ON cc.CONSTRAINT_SCHEMA = tc.CONSTRAINT_SCHEMA AND cc.CONSTRAINT_NAME = tc.CONSTRAINT_NAME "
                + "WHERE tc.CONSTRAINT_SCHEMA = '" + schema + "' AND tc.CONSTRAINT_TYPE = 'CHECK' ORDER BY tc.TABLE_NAME, tc.CONSTRAINT_NAME";
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, @Untainted long next) {
        return Optional.empty();
    }

    @Override
    public Optional<@Untainted String> identityInsert(@Untainted String table, boolean on) {
        return Optional.of("SET IDENTITY_INSERT " + table + (on ? " ON" : " OFF"));
    }

    /**
     * The length in bytes is asked, not {@code = ''}: Transact-SQL pads the shorter text with spaces before comparing, so a text of spaces equals the empty text, and {@code LEN}
     * leaves trailing spaces out too (<a href="https://learn.microsoft.com/en-us/sql/t-sql/language-elements/string-comparison-assignment">String comparison</a>,
     * <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/datalength-transact-sql">DATALENGTH</a>).
     */
    @Override
    public @Untainted String emptyText(@Untainted String expression) {
        return "DATALENGTH(" + expression + ") = 0";
    }

    // https://learn.microsoft.com/en-us/sql/t-sql/statements/create-database-transact-sql
    @Override
    public Optional<@Untainted String> databaseDefaultsQuery() {
        return Optional.of("SELECT CAST(NULL AS nvarchar(1)), CONVERT(nvarchar(128), DATABASEPROPERTYEX(DB_NAME(), 'Collation'))");
    }

    @Override
    public Optional<@Untainted String> createDatabase(@Untainted String name, @Untainted String characterSet, @Untainted String collation) {
        return Optional.of("CREATE DATABASE " + name + " COLLATE " + collation);
    }

    // https://learn.microsoft.com/en-us/sql/relational-databases/databases/set-a-database-to-single-user-mode
    @Override
    public List<@Untainted String> dropDatabase(@Untainted String name) {
        return List.of("ALTER DATABASE " + name + " SET SINGLE_USER WITH ROLLBACK IMMEDIATE", "DROP DATABASE " + name);
    }

    @Override
    public Optional<@Untainted String> databaseNamesQuery() {
        return Optional.of("SELECT name FROM sys.databases");
    }
}
