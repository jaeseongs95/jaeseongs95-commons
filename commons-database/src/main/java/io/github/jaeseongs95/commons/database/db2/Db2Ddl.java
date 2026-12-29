// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.db2;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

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
    public static final Db2Ddl INSTANCE = new Db2Ddl();

    private static final Pattern IDENTITY = Pattern.compile("\\bAS\\s+IDENTITY\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern START_WITH = Pattern.compile("\\bSTART\\s+WITH\\s+(\\d+)", Pattern.CASE_INSENSITIVE);

    private Db2Ddl() {
    }

    @Override
    public List<String> addColumns(@Untainted String table, List<Column> columns) {
        StringBuilder sql = new StringBuilder("ALTER TABLE ").append(table);
        for (Column column : columns) {
            sql.append(" ADD COLUMN ").append(column.name()).append(' ').append(column.definition());
        }
        return List.of(sql.toString());
    }

    @Override
    public List<String> dropColumns(@Untainted String table, List<@Untainted String> columns, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        // A name the table has not would be passed over by the copy, where DROP COLUMN refuses it.
        for (String dropped : columns) {
            if (currentColumns.stream().noneMatch(column -> column.name().equalsIgnoreCase(dropped))) {
                throw new IllegalArgumentException("The table " + table + " has no column " + dropped);
            }
        }
        List<Column> kept = currentColumns.stream().filter(column -> columns.stream().noneMatch(column.name()::equalsIgnoreCase)).toList();
        @Untainted String rebuilt = table + "_rebuild";
        StringJoiner definitions = new StringJoiner(", ", "CREATE TABLE " + rebuilt + " (", ")");
        StringJoiner names = new StringJoiner(", ");
        List<String> restarts = new ArrayList<>();
        for (Column column : kept) {
            definitions.add(column.name() + " " + column.definition());
            names.add(column.name());
            if (IDENTITY.matcher(column.definition()).find()) {
                Matcher start = START_WITH.matcher(column.definition());
                if (!start.find()) {
                    throw new IllegalArgumentException("The next value of the identity column " + table + "." + column.name() + " is not given.");
                }
                identityRestart(rebuilt, column.name(), Long.parseLong(start.group(1))).ifPresent(restarts::add);
            }
        }
        List<String> statements = new ArrayList<>();
        statements.add(definitions.toString());
        statements.add("INSERT INTO " + rebuilt + " (" + names + ") SELECT " + names + " FROM " + table);
        statements.addAll(restarts);
        statements.add("DROP TABLE " + table);
        statements.add("RENAME TABLE " + rebuilt + " TO " + table.substring(table.lastIndexOf('.') + 1));
        statements.addAll(currentIndexes);
        return statements;
    }

    /** {@code SET NOT NULL} leaves the table waiting for a reorganisation as {@code DROP COLUMN} does, so the table is made anew with the column's new definition. */
    @Override
    public List<String> setNotNull(@Untainted String table, @Untainted String column, List<Column> currentColumns, List<@Untainted String> currentIndexes) {
        Column changed = DdlSyntax.columnNamed(table, column, currentColumns);
        List<Column> columns = currentColumns.stream().map(each -> each.equals(changed) ? new Column(each.name(), each.definition() + " NOT NULL", each.type()) : each).toList();
        return dropColumns(table, List.of(), columns, currentIndexes);
    }

    @Override
    public @Untainted String schemaExistsQuery(@Untainted String schema) {
        return "SELECT 1 FROM SYSCAT.SCHEMATA WHERE SCHEMANAME = UPPER('" + schema + "')";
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
    public Optional<String> identityRestart(String table, String column, long next) {
        return Optional.of("ALTER TABLE " + table + " ALTER COLUMN " + column + " RESTART WITH " + next);
    }
}
