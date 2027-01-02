// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.h2;

import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.data.jdbc.core.dialect.JdbcH2Dialect;
import org.springframework.data.relational.core.dialect.LimitClause;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * H2's query dialect. It takes the ANSI forms of {@link SqlDialect}.
 *
 * <p>Row limit: <a href="https://h2database.com/html/commands.html#select">SELECT</a>. Parts of a time: <a href="https://h2database.com/html/functions.html#extract">EXTRACT</a>.
 *
 * <p>Probes: <a href="https://h2database.com/html/functions.html#char_length">CHAR_LENGTH</a>, <a href="https://h2database.com/html/functions.html#localtimestamp">LOCALTIMESTAMP</a>. The count of the encoding
 * probe is not judged: the documentation says only "the number of characters in a character string", without saying how a supplementary character counts, and H2 holds Java strings, so no encoding of
 * the database can lose the text: the value comparison is the whole judgment.
 */
public class H2Dialect extends JdbcH2Dialect implements SqlDialect {
    /** Singleton instance for the H2 query dialect. */
    public static final H2Dialect INSTANCE = new H2Dialect();

    private H2Dialect() {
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
        return false;
    }

    @Override
    public String databaseTimeProbe() {
        return "SELECT LOCALTIMESTAMP";
    }

    // https://h2database.com/html/functions.html#session_id
    @Override
    public @Untainted String sessionIdQuery() {
        return "SELECT SESSION_ID()";
    }

    // https://h2database.com/html/systemtables.html : INFORMATION_SCHEMA.SESSIONS.BLOCKER_ID
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT SESSION_ID FROM INFORMATION_SCHEMA.SESSIONS WHERE BLOCKER_ID = " + holder;
    }

    // https://h2database.com/html/commands.html#set_collation : a literal compares with the collation of the database; SET IGNORECASE makes new text columns VARCHAR_IGNORECASE.
    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM (VALUES (1)) AS one WHERE 'name' = 'NAME' OR 'name' = 'náme' OR EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.SETTINGS WHERE SETTING_NAME = 'IGNORECASE' AND SETTING_VALUE IN ('1', 'TRUE'))");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT TABLE_NAME || '.' || COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = CURRENT_SCHEMA AND DATA_TYPE = 'VARCHAR_IGNORECASE' ORDER BY 1");
    }
}
