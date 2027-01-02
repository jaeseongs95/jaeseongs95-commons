// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.postgres;

import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * PostgreSQL's DDL: the ANSI forms, and DDL that is part of the transaction.
 *
 * <p><a href="https://www.postgresql.org/docs/current/sql-altertable.html">ALTER TABLE</a> (several {@code ADD COLUMN}, {@code ALTER COLUMN ... RESTART}),
 * <a href="https://www.postgresql.org/docs/current/catalog-pg-constraint.html">pg_constraint</a>,
 * <a href="https://wiki.postgresql.org/wiki/Transactional_DDL_in_PostgreSQL:_A_Competitive_Analysis">transactional DDL</a>.
 */
public final class PostgresDdl implements DdlSyntax {
    /** Singleton instance for PostgreSQL DDL syntax. */
    public static final PostgresDdl INSTANCE = new PostgresDdl();

    private PostgresDdl() {
    }

    @Override
    public boolean dollarQuotes() {
        return true;
    }

    @Override
    public @Untainted String createIndex(IndexDefinition index) {
        return DdlSyntax.formatCreateIndex(index, false);
    }

    @Override
    public void emitOctetLength(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("OCTET_LENGTH(CAST(");
        emitExpr.run();
        sink.text(" AS TEXT))");
    }

    @Override
    public boolean ddlCommitsImmediately() {
        return false;
    }

    @Override
    public @Untainted String checksQuery(@Untainted String schema) {
        // The constraint name is unique per table only, so information_schema.check_constraints, which has no table, cannot be joined by it.
        return "SELECT c.relname, con.conname, SUBSTRING(pg_get_constraintdef(con.oid) FROM 7) FROM pg_constraint con "
                + "JOIN pg_class c ON c.oid = con.conrelid JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE n.nspname = '" + schema + "' AND con.contype = 'c' ORDER BY c.relname, con.conname";
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, @Untainted long next) {
        return Optional.of("ALTER TABLE " + table + " ALTER COLUMN " + column + " RESTART WITH " + next);
    }

    @Override
    public Optional<@Untainted String> dropSchemaWithContents(@Untainted String schema) {
        return Optional.of("DROP SCHEMA " + schema + " CASCADE");
    }
}
