// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.List;
import java.util.Objects;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * Compiles statements written in a closed, portable subset of ANSI SQL into target-specific SQL
 * using only the supplied {@link SqlTarget}. Rejects comments, vendor syntax, stacked statements,
 * positional placeholders, backslash escapes, and unsupported functions without echoing raw SQL
 * input, literals, or parameter names in exception messages.
 *
 * <p>Character-unit contract: {@code OCTET_LENGTH} returns identical UTF-8 byte lengths for
 * non-LOB character expressions across all seven supported engines (including non-UTF-8 SQL Server
 * collations). {@code SUBSTRING} and {@code POSITION} match across all seven engines for Basic
 * Multilingual Plane characters; for supplementary characters, all six server engines count Unicode
 * code points across {@code varcharType(...)}, {@code nvarcharType(...)}, literals, and bound
 * {@code :named} parameters, while H2 counts UTF-16 code units (slice or locate supplementary
 * characters in Java via {@link String#codePoints()} when targeting H2 as well). For
 * {@code CAST(... AS VARCHAR(n))}, SQL Server emits {@code NVARCHAR(n)} (maximum {@code n <= 4000})
 * and both SQL Server and H2 measure {@code n} in UTF-16 code units.
 */
public final class CommonSql {
    private CommonSql() {
    }

    /**
     * Tokenizes, parses, validates, and emits {@code ansiSql} for {@code target}.
     *
     * @param target the target database syntax bundle
     * @param ansiSql the fixed closed-ANSI SQL statement to compile
     * @return the compiled target SQL and ordered named-parameter binding list
     * @throws NullPointerException if {@code target} or {@code ansiSql} is {@code null}
     * @throws IllegalArgumentException if {@code ansiSql} is empty, malformed, exceeds maximum
     *     nesting depth, or uses disallowed syntax or unsupported constructs
     */
    public static CompiledQuery compile(SqlTarget target, @Untainted String ansiSql) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(ansiSql, "ansiSql");
        List<SqlToken> tokens = SqlLexer.tokenize(ansiSql);
        SqlAst.Statement ast = ClosedSqlParser.parse(tokens);
        return SqlEmitter.emit(target, ast);
    }
}
