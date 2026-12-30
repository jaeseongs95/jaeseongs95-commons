// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.oracle;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * Oracle's DDL (the syntax of 12.2). Columns are added with {@code ADD (...)}, a schema is a user the administrator made, and every DDL statement commits
 * ("implicitly commits the current transaction before and after every DDL statement"). There is no {@code information_schema}; unquoted names are stored in upper case.
 *
 * <p>The list of CHECKs has the {@code NOT NULL} columns as well (condition {@code "COL" IS NOT NULL}); {@code SEARCH_CONDITION} is a {@code LONG}, which a query cannot
 * filter, and a system-made name does not tell them apart (an unnamed CHECK has one too), so the caller passes them over by the condition. Tables in the recycle bin
 * ({@code BIN$...}) are left out.
 *
 * <p><a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/ALTER-TABLE.html">ALTER TABLE</a> (add_column_clause, drop_column_clause, identity_clause),
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/Types-of-SQL-Statements.html">DDL commits</a>,
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/refrn/ALL_CONSTRAINTS.html">ALL_CONSTRAINTS</a>,
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/refrn/ALL_USERS.html">ALL_USERS</a>,
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/LENGTH.html">LENGTHB</a>,
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/SUBSTR.html">SUBSTR</a>,
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/INSTR.html">INSTR</a>.
 */
public final class OracleDdl implements DdlSyntax {
    /** Singleton instance for Oracle DDL syntax. */
    public static final OracleDdl INSTANCE = new OracleDdl();

    private OracleDdl() {
    }

    @Override
    public boolean needsColumnMetadataForSetNotNull() {
        return true;
    }

    @Override
    public List<@Untainted String> addColumns(@Untainted String table, List<Column> columns) {
        if (columns.isEmpty()) {
            return List.of();
        }
        StringBuilder added = new StringBuilder("ALTER TABLE ").append(table).append(" ADD (");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                added.append(", ");
            }
            Column column = columns.get(i);
            added.append(column.name()).append(' ').append(column.definition());
        }
        added.append(')');
        return List.of(added.toString());
    }

    @Override
    public List<@Untainted String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        String target = unquote(column);
        for (Column existing : currentColumns) {
            if (unquote(existing.name()).equalsIgnoreCase(target)) {
                if (DdlSyntax.hasNotNull(existing.definition())) {
                    return List.of();
                }
                break;
            }
        }
        return List.of("ALTER TABLE " + table + " MODIFY " + column + " NOT NULL");
    }

    private static String unquote(String name) {
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
            return name.substring(1, name.length() - 1).replace("\"\"", "\"");
        }
        return name;
    }

    @Override
    public Optional<@Untainted String> createSchema(@Untainted String schema) {
        return Optional.empty();
    }

    @Override
    public @Untainted String schemaExistsQuery(@Untainted String schema) {
        return "SELECT 1 FROM ALL_USERS WHERE username = UPPER('" + schema + "')";
    }

    @Override
    public @Untainted String octetLength(@Untainted String expression) {
        return "LENGTHB(" + expression + ")";
    }

    /**
     * Emits {@code LENGTHB(...)} for non-LOB character expressions only; Oracle refuses
     * {@code CLOB} arguments with {@code ORA-22998}.
     */
    @Override
    public void emitOctetLength(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("LENGTHB(");
        emitExpr.run();
        sink.text(")");
    }

    @Override
    public @Untainted String substring(@Untainted String expression, @Untainted String from, @Untainted String length) {
        return "SUBSTR(" + expression + ", " + from + ", " + length + ")";
    }

    @Override
    public void emitSubstring(SqlFragmentSink sink, Runnable emitExpr, Runnable emitFrom, Runnable emitLength) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        Objects.requireNonNull(emitFrom, "emitFrom");
        Objects.requireNonNull(emitLength, "emitLength");
        sink.text("SUBSTR(");
        emitExpr.run();
        sink.text(", ");
        emitFrom.run();
        sink.text(", ");
        emitLength.run();
        sink.text(")");
    }

    @Override
    public @Untainted String position(@Untainted String sought, @Untainted String within) {
        return "INSTR(" + within + ", " + sought + ")";
    }

    @Override
    public void emitPosition(SqlFragmentSink sink, Runnable emitSought, Runnable emitWithin) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitSought, "emitSought");
        Objects.requireNonNull(emitWithin, "emitWithin");
        sink.text("INSTR(");
        emitWithin.run();
        sink.text(", ");
        emitSought.run();
        sink.text(")");
    }

    /** Oracle stores an empty text as NULL, so {@code = ''} is true of no row. */
    @Override
    public @Untainted String emptyText(@Untainted String expression) {
        return expression + " IS NULL";
    }

    @Override
    public boolean ddlCommitsImmediately() {
        return true;
    }

    @Override
    public @Untainted String checksQuery(@Untainted String schema) {
        return "SELECT table_name, constraint_name, search_condition FROM ALL_CONSTRAINTS WHERE owner = UPPER('" + schema + "') AND constraint_type = 'C' "
                + "AND table_name NOT LIKE 'BIN$%' ORDER BY table_name, constraint_name";
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
        return Optional.of(new StringBuilder("ALTER TABLE ").append(table).append(" MODIFY ").append(column)
                .append(" GENERATED BY DEFAULT AS IDENTITY (START WITH ").append(next).append(')').toString());
    }
}
