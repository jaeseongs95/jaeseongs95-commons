// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.function.Executable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;

/** What the database tests of this module share: the schema their tables are made in, how they are dropped, and how their shape is read from the driver. */
final class TestTables {
    /** The schema of {@link CommonsTestDatabaseProfile}. */
    static final String SCHEMA = "commons_test";

    private TestTables() {
    }

    /** A client of one connection, whose failures are the store's ({@link SqlErrors#translator}). */
    static JdbcClient jdbc(Connection connection) {
        SingleConnectionDataSource single = new SingleConnectionDataSource(connection, true);
        JdbcTemplate template = new JdbcTemplate(single);
        template.setExceptionTranslator(SqlErrors.translator(single));
        return JdbcClient.create(template);
    }

    /** The product of the server {@code connection} is on. */
    static DatabaseProduct product(Connection connection) throws SQLException {
        return DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName());
    }

    /** Makes the schema where a statement makes one and it is not there yet. */
    static void ensureSchema(Connection connection) throws SQLException {
        DdlSyntax ddl = product(connection).ddl();
        Optional<String> create = ddl.createSchema(SCHEMA);
        if (create.isEmpty()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            boolean found;
            try (ResultSet rows = statement.executeQuery(ddl.schemaExistsQuery(SCHEMA))) {
                found = rows.next();
            }
            if (!found) {
                statement.execute(create.orElseThrow());
            }
        }
    }

    static void drop(Connection connection, @Untainted String table) throws SQLException {
        if (!new SchemaMetadata(connection, SCHEMA).hasTable(table)) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            // PURGE: Oracle would keep a dropped table, and the names of its constraints, in the recycle bin.
            statement.execute("DROP TABLE " + SCHEMA + "." + table + (product(connection) == DatabaseProduct.ORACLE ? " PURGE" : ""));
        }
    }

    static void execute(Connection connection, @Untainted String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    static String stored(DatabaseMetaData metadata, String name) throws SQLException {
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    /** The columns of a table in their order, by their names in lower case, each with whether it takes NULL. */
    static Map<String, Boolean> columns(Connection connection, String table) throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        String schema = stored(metadata, SCHEMA);
        String name = stored(metadata, table);
        Map<String, Boolean> columns = new LinkedHashMap<>();
        try (ResultSet rows = metadata.getColumns(schemas ? connection.getCatalog() : schema, schemas ? SchemaMetadata.pattern(metadata, schema) : null,
                SchemaMetadata.pattern(metadata, name), "%")) {
            while (rows.next()) {
                if (name.equals(rows.getString("TABLE_NAME"))) {
                    String column = rows.getString("COLUMN_NAME");
                    columns.put(column.toLowerCase(Locale.ROOT), rows.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls);
                }
            }
        }
        return columns;
    }

    /** The names, in lower case, of the indexes of a table that hold no unique rule. */
    static java.util.List<String> plainIndexes(Connection connection, String table) throws SQLException {
        return new SchemaMetadata(connection, SCHEMA).plainIndexesOf(stored(connection.getMetaData(), table)).keySet().stream()
                .map(index -> index.toLowerCase(Locale.ROOT)).toList();
    }

    static void assertRefused(DatabaseFailure reason, Executable statement) {
        assertEquals(reason, assertThrows(DatabaseException.class, statement).code());
    }
}
