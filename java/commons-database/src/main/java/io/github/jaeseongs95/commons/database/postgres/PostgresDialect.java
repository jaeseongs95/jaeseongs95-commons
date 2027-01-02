// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.postgres;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;

import org.checkerframework.checker.tainting.qual.Untainted;

import org.springframework.data.jdbc.core.dialect.JdbcPostgresDialect;
import org.springframework.data.relational.core.dialect.LimitClause;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * PostgreSQL's query dialect. It takes the ANSI forms of {@link SqlDialect}.
 *
 * <p>Row limit: <a href="https://www.postgresql.org/docs/current/sql-select.html">SELECT</a>. Parts of a time: <a href="https://www.postgresql.org/docs/current/functions-datetime.html">EXTRACT</a> (numeric).
 *
 * <p>Probes: <a href="https://www.postgresql.org/docs/current/functions-string.html">char_length</a>, which counts characters, so a supplementary character is one. The time probe is
 * <a href="https://www.postgresql.org/docs/current/functions-datetime.html#FUNCTIONS-DATETIME-CURRENT">STATEMENT_TIMESTAMP</a>: {@code LOCALTIMESTAMP} is the start of the transaction. The JDBC driver gives
 * each session the time zone of the client's JVM (it sends {@code TimeZone} with the start-up message), so the probe is read together with the JVM's zone.
 *
 * <p>Insert or update: <a href="https://www.postgresql.org/docs/current/sql-insert.html#SQL-ON-CONFLICT">ON CONFLICT</a>. Table lock:
 * <a href="https://www.postgresql.org/docs/current/sql-lock.html">LOCK TABLE</a>. Collation: <a href="https://www.postgresql.org/docs/current/collation.html#COLLATION-NONDETERMINISTIC">nondeterministic collations</a>.
 */
public class PostgresDialect extends JdbcPostgresDialect implements SqlDialect {
    /** Singleton instance for the PostgreSQL query dialect. */
    public static final PostgresDialect INSTANCE = new PostgresDialect();

    private PostgresDialect() {
    }


    @Override
    public LimitClause limit() {
        return new RowLimitClause(this, super.limit().getClausePosition());
    }

    @Override
    public @Untainted String encodingProbe() {
        return "SELECT CHAR_LENGTH(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))";
    }

    @Override
    public boolean countsCodePoints() {
        return true;
    }

    @Override
    public String databaseTimeProbe() {
        return "SELECT CAST(STATEMENT_TIMESTAMP() AS TIMESTAMP)";
    }

    @Override
    public Optional<@Untainted String> insertOnConflict(@Untainted String table, List<@Untainted String> columns, List<@Untainted String> keys, List<@Untainted String> replaced,
            List<@Untainted String> incremented) {
        StringBuilder sql = new StringBuilder("INSERT INTO ").append(table).append(" AS merged (").append(String.join(", ", columns)).append(") VALUES (")
                .append(String.join(", ", Collections.nCopies(columns.size(), "?"))).append(") ON CONFLICT (").append(String.join(", ", keys)).append(") DO ");
        StringJoiner changes = new StringJoiner(", ", "UPDATE SET ", "").setEmptyValue("NOTHING");
        for (String column : replaced) {
            changes.add(column + " = EXCLUDED." + column);
        }
        for (String column : incremented) {
            changes.add(column + " = merged." + column + " + 1");
        }
        return Optional.of(sql.append(changes).toString());
    }

    /** <a href="https://www.postgresql.org/docs/current/sql-analyze.html">ANALYZE</a> runs in a transaction and samples the rows it has written itself. */
    @Override
    public Optional<@Untainted String> statisticsRefresh(@Untainted String table) {
        return Optional.of("ANALYZE " + table);
    }

    @Override
    public Optional<@Untainted String> lockTableExclusive(@Untainted String table) {
        return Optional.of("LOCK TABLE " + table + " IN EXCLUSIVE MODE");
    }

    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM pg_database WHERE datname = current_database() AND ('name' = 'NAME' OR 'name' = 'náme')");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT c.relname || '.' || a.attname FROM pg_attribute a JOIN pg_class c ON c.oid = a.attrelid JOIN pg_collation co ON co.oid = a.attcollation "
                + "WHERE c.relnamespace = (SELECT n.oid FROM pg_namespace n WHERE n.nspname = current_schema()) "
                + "AND c.relkind IN ('r', 'p') AND a.attnum > 0 AND NOT a.attisdropped AND NOT co.collisdeterministic ORDER BY 1");
    }

    // pgjdbc: the server's DETAIL line quotes the row ("Failing row contains ..."); the exception text goes to the log file.
    @Override
    public Map<String, String> driverProperties() {
        return Map.of("logServerErrorDetail", "false");
    }

    @Override
    public @Untainted String sessionIdQuery() {
        return "SELECT pg_backend_pid()";
    }

    // https://www.postgresql.org/docs/18/functions-info.html : pg_blocking_pids
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT pid FROM pg_stat_activity WHERE datname = current_database() AND " + holder + " = ANY(pg_blocking_pids(pid))";
    }

    // https://www.postgresql.org/docs/current/explicit-locking.html#ADVISORY-LOCKS
    @Override
    public Optional<@Untainted String> sessionLockQuery(@Untainted long key) {
        return Optional.of("SELECT 1 FROM (SELECT pg_advisory_lock(" + key + ")) AS held");
    }

    @Override
    public Optional<@Untainted String> connectionLimitQuery() {
        return Optional.of("SELECT (SELECT rolconnlimit FROM pg_roles WHERE rolname = current_user), (SELECT rolconnlimit FROM pg_roles WHERE rolname = ?),"
                + " (SELECT datconnlimit FROM pg_database WHERE datname = current_database())");
    }
}
