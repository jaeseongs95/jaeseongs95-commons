// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.postgres;

import java.util.Optional;

import org.springframework.data.jdbc.core.dialect.JdbcPostgresDialect;
import org.springframework.data.relational.core.dialect.LimitClause;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * PostgreSQL's query dialect. It takes the ANSI forms of {@link SqlDialect}.
 *
 * <p>Row limit: <a href="https://www.postgresql.org/docs/current/sql-select.html">SELECT</a>. Parts of a time: <a href="https://www.postgresql.org/docs/current/functions-datetime.html">EXTRACT</a> (numeric).
 *
 * <p>Probes: <a href="https://www.postgresql.org/docs/current/functions-string.html">char_length</a>, which counts characters, so a supplementary character is one. There is no database time probe: the JDBC
 * driver gives each session the time zone of the client's JVM (it sends {@code TimeZone} with the start-up message), so a query would only answer the server's own zone.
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
    public String encodingProbe() {
        return "SELECT CHAR_LENGTH(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))";
    }

    @Override
    public boolean countsCodePoints() {
        return true;
    }

    @Override
    public Optional<String> databaseTimeProbe() {
        return Optional.empty();
    }
}
