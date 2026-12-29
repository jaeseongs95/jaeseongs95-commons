// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.h2;

import java.util.Optional;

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
    public String encodingProbe() {
        return "SELECT CHAR_LENGTH(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))";
    }

    @Override
    public boolean countsCodePoints() {
        return false;
    }

    @Override
    public Optional<String> databaseTimeProbe() {
        return Optional.of("SELECT LOCALTIMESTAMP");
    }
}
