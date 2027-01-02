// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.sqlserver;

import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jdbc.core.dialect.JdbcSqlServerDialect;
import org.springframework.data.relational.core.dialect.LimitClause;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * SQL Server's query dialect. A row limit is part of the
 * <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/select-order-by-clause-transact-sql">ORDER BY clause</a> and has an {@code OFFSET} before it, so a limit alone skips no rows.
 *
 * <p>Probes: there is no {@code CHAR_LENGTH}; {@code LEN} counts a supplementary character as one when the collation is supplementary-character aware ({@code _SC} or {@code _UTF8} on {@code VARCHAR},
 * whereas {@code _UTF8} does not apply {@code _SC} semantics to {@code NVARCHAR} under {@code Latin1_General_100_BIN2_UTF8})
 * (<a href="https://learn.microsoft.com/en-us/sql/relational-databases/collations/collation-and-unicode-support">collation and Unicode support</a>, Supplementary characters). Accordingly,
 * {@link SqlServerDdl#emitOctetLength}, {@link SqlServerDdl#emitSubstring}, and {@link SqlServerDdl#emitPosition} convert inputs via
 * {@code CAST(CAST(... AS NVARCHAR(MAX)) COLLATE Latin1_General_100_BIN2_UTF8 AS VARCHAR(MAX))} so {@code VARCHAR}, {@code NVARCHAR}, and bound {@code :named} parameters all use UTF-8 bytes and
 * Unicode code points regardless of the column or database collation. The probe cast is to {@code VARCHAR}, not {@code NVARCHAR}: {@code NVARCHAR} is UTF-16 whatever the collation and would always
 * pass, while the schema's {@code VARCHAR} holds the text whole only with a UTF-8 collation (SQL Server 2019 or later); a Korean (code page 949) collation holds the Korean syllables but not the
 * emoji, which comes back as {@code ?}
 * (<a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/char-and-varchar-transact-sql">char and varchar</a>); <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/len-transact-sql">LEN</a>
 * drops trailing spaces. <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/sysdatetime-transact-sql">SYSDATETIME</a> is the clock of the computer of the instance.
 */
public class SqlServerDialect extends JdbcSqlServerDialect implements SqlDialect {
    /** Singleton instance for the SQL Server query dialect. */
    public static final SqlServerDialect INSTANCE = new SqlServerDialect();

    private SqlServerDialect() {
    }


    @Override
    public LimitClause limit() {
        return new RowLimitClause(this, super.limit().getClausePosition());
    }

    @Override
    public @Untainted String rowLimit(@Untainted String parameter) {
        return "OFFSET 0 ROWS FETCH NEXT " + parameter + " ROWS ONLY";
    }

    @Override
    public boolean limitNeedsOrder() {
        return true;
    }

    @Override
    public boolean likeReadsBrackets() {
        return true;
    }

    /** The one {@code OFFSET} of the clause is the caller's, so the {@code OFFSET 0} of {@link #rowLimit} is not repeated. */
    @Override
    public @Untainted String rowLimitOffset(@Untainted String limit, @Untainted String offset) {
        SqlDialect.rejectPositional(limit, offset);
        return rowOffset(offset) + " FETCH NEXT " + limit + " ROWS ONLY";
    }

    /** SQL Server has no {@code FOR UPDATE} outside a cursor; the <a href="https://learn.microsoft.com/en-us/sql/t-sql/queries/hints-transact-sql-table">table hint</a> stands after the table. */
    @Override
    public @Untainted String lockedSelect(@Untainted String columns, @Untainted String table, @Untainted String rest) {
        return "SELECT " + columns + " FROM " + table + " WITH (UPDLOCK, ROWLOCK) " + rest;
    }

    /** SQL Server has no {@code EXTRACT}; <a href="https://learn.microsoft.com/en-us/sql/t-sql/functions/datepart-transact-sql">DATEPART</a> gives a whole number. */
    @Override
    public @Untainted String timeField(TimeField field, @Untainted String column) {
        @Untainted String part = switch (field) {
            case YEAR -> "YEAR";
            case MONTH -> "MONTH";
            case DAY -> "DAY";
            case HOUR -> "HOUR";
            case MINUTE -> "MINUTE";
        };
        return "DATEPART(" + part + ", " + column + ")";
    }

    @Override
    public @Untainted String castIntegerType() {
        return "INT";
    }

    /**
     * Emits {@code NVARCHAR(<length>)}, whose length is measured in UTF-16 code units (maximum
     * {@code 4000} for non-{@code MAX} {@code NVARCHAR}).
     */
    @Override
    public @Untainted String castVarcharType(@Untainted int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1.");
        }
        return "NVARCHAR(" + length + ")";
    }

    @Override
    public @Untainted String castTimestampType() {
        return "DATETIME2(3)";
    }

    @Override
    public @Untainted String dateLiteral(@Untainted String isoDate) {
        return "CAST('" + SqlDialect.validateIsoDate(isoDate) + "' AS DATE)";
    }

    @Override
    public @Untainted String timestampLiteral(@Untainted String isoTimestamp) {
        @Untainted String valid = SqlDialect.validateIsoTimestamp(isoTimestamp);
        return "CAST('" + valid.replace(' ', 'T') + "' AS DATETIME2(3))";
    }

    @Override
    public void emitPagination(SqlFragmentSink sink, @Nullable Runnable emitOffset, @Nullable Runnable emitLimit) {
        Objects.requireNonNull(sink, "sink");
        if (emitLimit == null && emitOffset == null) {
            return;
        }
        sink.text(" OFFSET ");
        if (emitOffset != null) {
            emitOffset.run();
        } else {
            sink.text("0");
        }
        sink.text(" ROWS");
        if (emitLimit != null) {
            sink.text(" FETCH NEXT ");
            emitLimit.run();
            sink.text(" ROWS ONLY");
        }
    }

    @Override
    public Optional<@Untainted String> fromTableLockHint() {
        return Optional.of("WITH (UPDLOCK, ROWLOCK)");
    }

    @Override
    public Optional<@Untainted String> trailingRowLockClause() {
        return Optional.empty();
    }

    @Override
    public boolean supportsOrderByNullsOrdering() {
        return false;
    }

    @Override
    public @Untainted String encodingProbe() {
        return "SELECT LEN(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))";
    }

    @Override
    public boolean countsCodePoints() {
        return true;
    }

    @Override
    public String databaseTimeProbe() {
        return "SELECT SYSDATETIME()";
    }

    /** The driver logs a warning and sets nothing: SQL Server has no schema of a session. */
    @Override
    public boolean setsSessionSchema() {
        return false;
    }

    @Override
    public boolean releasesSavepoints() {
        return false;
    }

    /** A read of one row, which an empty table answers too, with an exclusive lock of the table held to the end of the transaction. */
    @Override
    public Optional<@Untainted String> lockTableExclusive(@Untainted String table) {
        return Optional.of("SELECT TOP (1) 1 FROM " + table + " WITH (TABLOCKX, HOLDLOCK)");
    }

    @Override
    public @Untainted String sessionIdQuery() {
        return "SELECT @@SPID";
    }

    // https://learn.microsoft.com/en-us/sql/relational-databases/system-dynamic-management-views/sys-dm-exec-requests-transact-sql
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT session_id FROM sys.dm_exec_requests WHERE blocking_session_id = " + holder;
    }

    // https://learn.microsoft.com/en-us/sql/relational-databases/system-stored-procedures/sp-getapplock-transact-sql : a lock of the Session owner needs no transaction,
    // any account may take one (public), it is the current database's, and it ends when the session is logged out. A result of 0 or more is the lock.
    @Override
    public Optional<@Untainted String> sessionLockQuery(@Untainted long key) {
        return Optional.of(applicationLock(key, -1));
    }

    @Override
    public Optional<@Untainted String> trySessionLockQuery(@Untainted long key) {
        return Optional.of(applicationLock(key, 0));
    }

    private static @Untainted String applicationLock(@Untainted long key, @Untainted int timeoutMillis) {
        return "SET NOCOUNT ON; DECLARE @result int; EXEC @result = sys.sp_getapplock @Resource = N'session-lock:" + Long.toHexString(key)
                + "', @LockMode = 'Exclusive', @LockOwner = 'Session', @LockTimeout = " + timeoutMillis + "; SELECT CASE WHEN @result >= 0 THEN 1 ELSE 0 END";
    }

    // https://learn.microsoft.com/en-us/sql/relational-databases/collations/collation-and-unicode-support : _CI ignores case and _AI accents; a binary collation has neither.
    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM sys.databases WHERE name = DB_NAME() AND (collation_name LIKE '%!_CI%' ESCAPE '!' OR collation_name LIKE '%!_AI%' ESCAPE '!')");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT t.name + '.' + c.name FROM sys.columns c JOIN sys.tables t ON t.object_id = c.object_id WHERE t.schema_id = SCHEMA_ID() AND (c.collation_name LIKE '%!_CI%' ESCAPE '!' OR c.collation_name LIKE '%!_AI%' ESCAPE '!') ORDER BY 1");
    }
}
