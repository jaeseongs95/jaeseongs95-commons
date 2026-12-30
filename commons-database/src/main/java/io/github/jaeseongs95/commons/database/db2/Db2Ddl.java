// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.db2;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * Db2's DDL (Linux, UNIX and Windows). Several columns are added by repeating {@code ADD COLUMN} with no comma. DDL is part of the unit of work. There is no
 * {@code information_schema}; unquoted names are stored in upper case.
 *
 * <p>{@code DROP COLUMN} is a REORG-recommended change: the table then waits for a classic reorganisation (SQL0668N reason code 7) that only the {@code REORG} command or a
 * procedure does. So {@link #dropColumns} makes the table anew without the columns: create, copy, drop the old one, rename. {@code RENAME TABLE} takes an unqualified new
 * name and refuses a table that a view-like object, a trigger or a foreign key uses; the tables rebuilt here must have none of these when columns are dropped.
 *
 * <p>The caller of {@link #dropColumns} gives in {@code currentColumns} every column of the table in its order, the definition of an identity column with
 * {@code (START WITH n)} for the next value it is to give out, and in {@code currentIndexes} the statements that make the primary key, the unique constraints and the
 * indexes again ({@code ALTER TABLE t ADD PRIMARY KEY (...)}, {@code CREATE INDEX ...}), none of them over a dropped column: a new table has none of them.
 *
 * <p>A GRANT given to another account on the old table is not carried over to the new one: the product uses one account, which owns the schema, to migrate and to run.
 *
 * <p><a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=statements-alter-table">ALTER TABLE</a> (ADD COLUMN, DROP COLUMN and reorg pending, RESTART WITH),
 * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=statements-rename">RENAME</a>,
 * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=statements-rollback">ROLLBACK</a>,
 * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=views-syscatchecks">SYSCAT.CHECKS</a>,
 * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=views-syscatschemata">SYSCAT.SCHEMATA</a>.
 */
public final class Db2Ddl implements DdlSyntax {
    /** Singleton instance for Db2 DDL syntax. */
    public static final Db2Ddl INSTANCE = new Db2Ddl();

    private static final Pattern IDENTITY = Pattern.compile("\\bAS\\s+IDENTITY\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern START_WITH = Pattern.compile("\\bSTART\\s+WITH\\s+(\\d+)", Pattern.CASE_INSENSITIVE);

    private Db2Ddl() {
    }

    @Override
    public boolean rebuildsOnColumnChange() {
        return true;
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
        StringBuilder sql = new StringBuilder("ALTER TABLE ").append(table);
        for (Column column : columns) {
            sql.append(" ADD COLUMN ").append(column.name()).append(' ').append(column.definition());
        }
        return List.of(sql.toString());
    }

    @Override
    public List<@Untainted String> dropColumns(@Untainted String table, List<@Untainted String> columns, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        if (columns.isEmpty()) {
            return List.of();
        }
        // A name the table has not would be passed over by the copy, where DROP COLUMN refuses it.
        Set<Column> droppedColumns = new HashSet<>();
        for (String dropped : columns) {
            droppedColumns.add(DdlSyntax.columnNamed(table, dropped, currentColumns));
        }
        List<Column> kept = currentColumns.stream().filter(column -> !droppedColumns.contains(column)).toList();
        return rebuild(table, kept, currentIndexes);
    }

    /** {@code SET NOT NULL} leaves the table waiting for a reorganisation as {@code DROP COLUMN} does, so the table is made anew with the column's new definition. */
    @Override
    public List<@Untainted String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        Column changed = DdlSyntax.columnNamed(table, column, currentColumns);
        if (DdlSyntax.hasNotNull(changed.definition())) {
            return List.of();
        }
        List<Column> columns = currentColumns.stream().map(each -> each.equals(changed) ? new Column(each.name(), each.definition() + " NOT NULL", each.type()) : each).toList();
        return rebuild(table, columns, currentIndexes);
    }

    private List<@Untainted String> rebuild(@Untainted String table, List<Column> kept, List<@Untainted String> currentIndexes) {
        @Untainted String rebuilt = rebuildTableName(table);
        StringBuilder definitions = new StringBuilder("CREATE TABLE ").append(rebuilt).append(" (");
        StringBuilder names = new StringBuilder();
        List<@Untainted String> restarts = new ArrayList<>();
        for (int i = 0; i < kept.size(); i++) {
            Column column = kept.get(i);
            if (i > 0) {
                definitions.append(", ");
                names.append(", ");
            }
            definitions.append(column.name()).append(' ').append(column.definition());
            names.append(column.name());
            if (IDENTITY.matcher(column.definition()).find()) {
                Matcher start = START_WITH.matcher(column.definition());
                if (!start.find()) {
                    throw new IllegalArgumentException("The next value of the identity column " + table + "." + column.name() + " is not given.");
                }
                identityRestart(rebuilt, column.name(), Long.parseLong(start.group(1))).ifPresent(restarts::add);
            }
        }
        definitions.append(')');
        @Untainted String columnList = names.toString();
        List<@Untainted String> statements = new ArrayList<>();
        statements.add(definitions.toString());
        statements.add("INSERT INTO " + rebuilt + " (" + columnList + ") SELECT " + columnList + " FROM " + table);
        statements.addAll(restarts);
        statements.add("DROP TABLE " + table);
        statements.add("RENAME TABLE " + rebuilt + " TO " + unqualifiedTableName(table));
        statements.addAll(currentIndexes);
        return statements;
    }

    private static @Untainted String rebuildTableName(@Untainted String table) {
        if (table.endsWith("\"")) {
            return table.substring(0, table.length() - 1) + "_rebuild\"";
        }
        return table + "_rebuild";
    }

    private static @Untainted String unqualifiedTableName(@Untainted String table) {
        int lastUnquotedDot = -1;
        boolean inQuotes = false;
        for (int i = 0; i < table.length(); i++) {
            char c = table.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < table.length() && table.charAt(i + 1) == '"') {
                        i++;
                    } else {
                        inQuotes = false;
                    }
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == '.') {
                lastUnquotedDot = i;
            }
        }
        return lastUnquotedDot < 0 ? table : table.substring(lastUnquotedDot + 1);
    }

    @Override
    public @Untainted String schemaExistsQuery(@Untainted String schema) {
        return "SELECT 1 FROM SYSCAT.SCHEMATA WHERE SCHEMANAME = UPPER('" + schema + "')";
    }

    @Override
    public @Untainted String position(@Untainted String sought, @Untainted String within) {
        return "POSITION(" + sought + " IN " + within + " USING CODEUNITS32)";
    }

    @Override
    public void emitPosition(SqlFragmentSink sink, Runnable emitSought, Runnable emitWithin) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitSought, "emitSought");
        Objects.requireNonNull(emitWithin, "emitWithin");
        sink.text("POSITION(");
        emitSought.run();
        sink.text(" IN ");
        emitWithin.run();
        sink.text(" USING CODEUNITS32)");
    }

    @Override
    public @Untainted String substring(@Untainted String expression, @Untainted String from, @Untainted String length) {
        return "SUBSTRING(" + expression + ", " + from + ", " + length + ", CODEUNITS32)";
    }

    @Override
    public void emitSubstring(SqlFragmentSink sink, Runnable emitExpr, Runnable emitFrom, Runnable emitLength) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        Objects.requireNonNull(emitFrom, "emitFrom");
        Objects.requireNonNull(emitLength, "emitLength");
        sink.text("SUBSTRING(");
        emitExpr.run();
        sink.text(", ");
        emitFrom.run();
        sink.text(", ");
        emitLength.run();
        sink.text(", CODEUNITS32)");
    }

    @Override
    public void emitOctetLength(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("OCTET_LENGTH(CAST(");
        emitExpr.run();
        sink.text(" AS VARCHAR(32672)))");
    }

    /**
     * A long text is a CLOB, and an expression that results in a CLOB is not permitted in a basic predicate
     * (<a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=list-character-strings">Character strings</a>); its length is asked instead.
     */
    @Override
    public @Untainted String emptyText(@Untainted String expression) {
        return "LENGTH(" + expression + ") = 0";
    }

    @Override
    public boolean ddlCommitsImmediately() {
        return false;
    }

    @Override
    public @Untainted String checksQuery(@Untainted String schema) {
        return "SELECT TABNAME, CONSTNAME, TEXT FROM SYSCAT.CHECKS WHERE TABSCHEMA = UPPER('" + schema + "') AND TYPE = 'C' ORDER BY TABNAME, CONSTNAME";
    }

    /**
     * {@code NEXTCACHEFIRSTVALUE} of {@code SYSCAT.COLIDENTATTRIBUTES}: "The first value available to be assigned in the next cache block. If no caching, the next value available
     * to be assigned." With a cache it lies past the values still in the cache, which leaves a gap and never gives a value twice.
     * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=views-syscatcolidentattributes">SYSCAT.COLIDENTATTRIBUTES</a>
     */
    @Override
    public Optional<@Untainted String> identityNextValueQuery(@Untainted String schema, @Untainted String table, @Untainted String column) {
        return Optional.of("SELECT NEXTCACHEFIRSTVALUE FROM SYSCAT.COLIDENTATTRIBUTES WHERE TABSCHEMA = UPPER('" + schema + "') AND TABNAME = UPPER('" + table
                + "') AND COLNAME = UPPER('" + column + "')");
    }

    @Override
    public Optional<@Untainted String> identityNextValueQuery() {
        return Optional.of("SELECT NEXTCACHEFIRSTVALUE FROM SYSCAT.COLIDENTATTRIBUTES WHERE TABSCHEMA = UPPER(?) AND TABNAME = UPPER(?) AND COLNAME = UPPER(?)");
    }

    @Override
    public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
        return Optional.of(new StringJoiner(" ").add("ALTER TABLE").add(table).add("ALTER COLUMN").add(column).add("RESTART WITH").add(Long.toString(next)).toString());
    }
}
