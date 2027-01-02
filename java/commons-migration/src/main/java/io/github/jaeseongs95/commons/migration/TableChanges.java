// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptStatementFailedException;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/** Runs the statements of a script, among them those whose spelling depends on the table as it is when their turn comes. */
final class TableChanges {
    private TableChanges() {
    }

    static List<ScriptTranslator.TableChange> of(ScriptTranslator translator, @Untainted String sql) {
        return Stream.<ScriptTranslator.TableChange>concat(translator.columnDrops(sql).stream(), translator.notNulls(sql).stream())
                .sorted(Comparator.comparingInt(ScriptTranslator.TableChange::start)).toList();
    }

    static void change(Connection connection, JdbcClient jdbc, String file, ScriptTranslator.TableChange change, SqlTarget sqlTarget) {
        try {
            alter(connection, jdbc, change, sqlTarget);
        } catch (SQLException | IllegalArgumentException failure) {
            throw new DataAccessResourceFailureException("The table of a column change in " + file + " could not be read", failure);
        }
    }

    /** Runs a part of a script; each statement that changes a table as it is (removes columns, sets NOT NULL) is spelled when its turn comes, for the table as the statements before it left it. */
    static void runText(Connection connection, JdbcClient jdbc, String file, @Untainted String sql, ScriptTranslator translator, SqlTarget sqlTarget) {
        int done = 0;
        for (ScriptTranslator.TableChange change : of(translator, sql)) {
            populate(connection, file, sql.substring(done, change.start()), sqlTarget.ddl().dollarQuotes());
            change(connection, jdbc, file, change, sqlTarget);
            done = change.end();
        }
        populate(connection, file, sql.substring(done), sqlTarget.ddl().dollarQuotes());
    }

    /**
     * Makes the change as the product does it, for the table as it is now. A product that makes the table anew gives an identity column its next value from the definition, so the
     * definition of each one says it ({@link #nextIdentityValue}). Catalog metadata is read lazily: only products that rebuild tables or restate column definitions inspect columns,
     * and only products that rebuild tables inspect identity next values and indexes.
     */
    private static void alter(Connection connection, JdbcClient jdbc, ScriptTranslator.TableChange change, SqlTarget sqlTarget) throws SQLException {
        DdlSyntax ddl = sqlTarget.ddl();
        @Untainted String qualifiedTable = change.table();
        int dot = qualifiedTable.indexOf('.');
        @Untainted String schema;
        @Untainted String name;
        SchemaMetadata table;
        if (dot > 0) {
            schema = qualifiedTable.substring(0, dot);
            name = qualifiedTable.substring(dot + 1);
            table = new SchemaMetadata(connection, schema, ddl);
        } else {
            name = qualifiedTable;
            table = SchemaMetadata.forCurrentSchema(connection, ddl);
            schema = table.resolvedSchema();
        }
        boolean rebuilds = ddl.rebuildsOnColumnChange();
        boolean needColumns = rebuilds || (change instanceof ScriptTranslator.NotNull && ddl.needsColumnMetadataForSetNotNull());
        List<DdlSyntax.Column> current = List.of();
        boolean alreadyNotNull = false;
        if (needColumns) {
            // The metadata holds the schema as the catalog stores it; folding it once more would lose the letters of a quoted current schema.
            String storedSchema = table.resolvedSchema();
            String storedTable = table.stored(name);
            Optional<Map<String, String>> defaults = ddl.columnDefaultsQuery().map(query -> {
                Map<String, String> found = new HashMap<>();
                jdbc.sql(query).params(storedSchema, storedTable).query((RowCallbackHandler) row -> found.put(row.getString(1), row.getString(2)));
                return found;
            });
            List<TableRebuild.TableColumn> metadataColumns = TableRebuild.columnsOf(table, name, sqlTarget.columnTypes(), defaults.orElse(null));
            Map<String, TableRebuild.CatalogColumn> catalog = catalogColumns(jdbc, ddl, storedSchema, storedTable);
            if (rebuilds && change instanceof ScriptTranslator.NotNull required) {
                DdlSyntax.Column targetColumn = DdlSyntax.columnNamed(qualifiedTable, table.stored(required.column()),
                        metadataColumns.stream().map(TableRebuild.TableColumn::column).toList());
                alreadyNotNull = DdlSyntax.hasNotNull(targetColumn.definition());
            }
            boolean needsIdentityNext = rebuilds && !alreadyNotNull;
            List<DdlSyntax.Column> built = new ArrayList<>(metadataColumns.size());
            @Untainted String identityClause = sqlTarget.columnTypes().identityClause();
            for (TableRebuild.TableColumn entry : metadataColumns) {
                DdlSyntax.Column column = entry.column();
                if (needsIdentityNext && entry.identity()) {
                    long next = nextIdentityValue(jdbc, ddl, schema, name, qualifiedTable, column.name());
                    @Untainted String def = column.definition();
                    int at = def.indexOf(identityClause);
                    int after = at + identityClause.length();
                    @Untainted String restarted = at < 0 ? def
                            : def.substring(0, after) + " (START WITH " + next + ")" + def.substring(after);
                    column = new DdlSyntax.Column(column.name(), restarted, column.type());
                }
                TableRebuild.CatalogColumn found = catalog.get(column.name());
                if (found != null) {
                    column = TableRebuild.restated(column, found);
                }
                built.add(column);
            }
            current = built;
        }
        List<@Untainted String> statements = switch (change) {
            case ScriptTranslator.ColumnDrop drop -> {
                List<@Untainted String> columns = new ArrayList<>();
                for (@Untainted String column : drop.columns()) {
                    columns.add(table.stored(column));
                }
                List<@Untainted String> indexes = rebuilds ? TableRebuild.indexStatements(table, name, schema, ddl, columns) : List.of();
                yield ddl.dropColumns(drop.table(), columns, current, indexes);
            }
            case ScriptTranslator.NotNull required -> {
                List<@Untainted String> indexes = rebuilds && !alreadyNotNull ? TableRebuild.indexStatements(table, name, schema, ddl, List.of()) : List.of();
                yield ddl.setNotNull(required.table(), table.stored(required.column()), current, indexes);
            }
        };
        statements.forEach(statement -> jdbc.sql(statement).update());
    }

    /** What the catalog says of each column, where the product restates a column with its statement that changes it: what the restated definition leaves out is lost. */
    private static Map<String, TableRebuild.CatalogColumn> catalogColumns(JdbcClient jdbc, DdlSyntax ddl, String schema, String table) {
        Map<String, TableRebuild.CatalogColumn> columns = new HashMap<>();
        ddl.columnRestatementQuery().ifPresent(query -> jdbc.sql(query).params(schema, table).query((RowCallbackHandler) row -> {
            String name = row.getString(1);
            long spatialReference = row.getLong(8);
            @Nullable Long reference = row.wasNull() ? null : spatialReference;
            columns.put(name, new TableRebuild.CatalogColumn(row.getString(2), row.getString(3), row.getString(4), Objects.requireNonNullElse(row.getString(5), ""),
                    row.getString(6), row.getString(7), reference));
        }));
        return columns;
    }

    /**
     * The value a rebuilt identity column is to give out next: one past the highest value the table holds, or the value the database's catalog says it would give out, whichever is
     * larger, so that the number of a removed last row is not given out a second time.
     */
    private static long nextIdentityValue(JdbcClient jdbc, DdlSyntax ddl, String schema, String table, @Untainted String qualifiedTable, @Untainted String column) {
        long past = jdbc.sql("SELECT COALESCE(MAX(" + column + "), 0) FROM " + qualifiedTable).query(Long.class).single() + 1;
        return ddl.identityNextValueQuery()
                .flatMap(query -> jdbc.sql(query).params(schema, table, column).query(Long.class).list().stream().filter(Objects::nonNull).findFirst())
                .map(catalog -> Math.max(catalog, past))
                .orElse(past);
    }

    /**
     * Runs a part of a script with Spring's script reader. A part with no statement is nothing to run. A last statement without its semicolon gets one on a line of its own, so that
     * a trailing line comment does not swallow it and Spring does not take the line break for the separator of a text that has no semicolon at all. Spring's reader does not know
     * dollar quoting and would split inside such a string, so the statements of a part that has one are run as they are split here.
     */
    static void populate(Connection connection, String file, @Untainted String sql, boolean dollarQuotes) {
        List<ScriptTranslator.Sentence> sentences = ScriptTranslator.sentences(sql, dollarQuotes);
        if (sentences.isEmpty()) {
            return;
        }
        if (ScriptTranslator.hasDollarQuotes(sql, dollarQuotes)) {
            execute(connection, file, sql, sentences);
            return;
        }
        @Untainted String terminated = sentences.getLast().terminated() ? sql : sql + "\n;";
        new ResourceDatabasePopulator(false, false, StandardCharsets.UTF_8.name(), new ByteArrayResource(terminated.getBytes(StandardCharsets.UTF_8), file))
                .populate(connection);
    }

    /** Runs each statement as one JDBC statement; a failure is the one Spring's script reader would have thrown. */
    private static void execute(Connection connection, String file, String sql, List<ScriptTranslator.Sentence> sentences) {
        int number = 0;
        for (ScriptTranslator.Sentence sentence : sentences) {
            number++;
            try (Statement statement = connection.createStatement()) {
                statement.execute(sentence.code());
            } catch (SQLException failure) {
                throw new ScriptStatementFailedException(sentence.code(), number,
                        new EncodedResource(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8), file), StandardCharsets.UTF_8), failure);
            }
        }
    }
}
