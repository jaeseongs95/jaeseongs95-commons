// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

/** What a driver's metadata says about the schema of the scripts, on H2: it stores an unquoted name in upper case. */
class SchemaMetadataTest {
    private EmbeddedDatabase database;
    private Connection connection;

    @BeforeEach
    void open() throws SQLException {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        connection = database.getConnection();
    }

    @AfterEach
    void close() throws SQLException {
        connection.close();
        database.shutdown();
    }

    private void run(String... statements) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    @Test
    void aSchemaIsThereOnceItIsMade() throws SQLException {
        SchemaMetadata schema = new SchemaMetadata(connection, "app");
        assertFalse(schema.exists());
        run("CREATE SCHEMA app");
        assertTrue(schema.exists());
    }

    /** The underscore of a name is a wildcard in the metadata's search patterns. */
    @Test
    void aTableWithALikeNameIsNotTheTable() throws SQLException {
        run("CREATE SCHEMA app", "CREATE TABLE app.schemaXhistory (id INTEGER)");
        assertFalse(new SchemaMetadata(connection, "app").hasTable("schema_history"));
    }

    @Test
    void aTableOfAnotherSchemaIsNotTheTable() throws SQLException {
        run("CREATE SCHEMA app", "CREATE SCHEMA other", "CREATE TABLE other.schema_history (id INTEGER)");
        assertFalse(new SchemaMetadata(connection, "app").hasTable("schema_history"));
    }

    @Test
    void aForeignKeyOfTwoColumnsIsNamedOnce() throws SQLException {
        run("CREATE SCHEMA app", "CREATE TABLE app.parent (a INTEGER NOT NULL, b INTEGER NOT NULL, PRIMARY KEY (a, b))",
                "CREATE TABLE app.child (x INTEGER, y INTEGER, CONSTRAINT child_parent FOREIGN KEY (x, y) REFERENCES app.parent (a, b))");
        assertEquals(List.of("CHILD_PARENT"), new SchemaMetadata(connection, "app").foreignKeysOf("CHILD"));
    }
}
