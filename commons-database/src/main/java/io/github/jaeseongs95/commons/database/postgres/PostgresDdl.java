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
 * <a href="https://www.postgresql.org/docs/current/infoschema-check-constraints.html">check_constraints</a>,
 * <a href="https://wiki.postgresql.org/wiki/Transactional_DDL_in_PostgreSQL:_A_Competitive_Analysis">transactional DDL</a>.
 */
public final class PostgresDdl implements DdlSyntax {
    /** Singleton instance for PostgreSQL DDL syntax. */
    public static final PostgresDdl INSTANCE = new PostgresDdl();

    private PostgresDdl() {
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
        return "SELECT tc.table_name, tc.constraint_name, cc.check_clause FROM information_schema.table_constraints tc "
                + "JOIN information_schema.check_constraints cc ON cc.constraint_schema = tc.constraint_schema AND cc.constraint_name = tc.constraint_name "
                + "WHERE tc.constraint_schema = '" + schema + "' AND tc.constraint_type = 'CHECK' ORDER BY tc.table_name, tc.constraint_name";
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
        return Optional.of(new StringBuilder("ALTER TABLE ").append(table).append(" ALTER COLUMN ").append(column).append(" RESTART WITH ").append(next).toString());
    }
}
