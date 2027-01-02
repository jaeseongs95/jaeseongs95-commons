// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** The statements of {@link DdlSyntax} run on the database of the run, and what the table is afterwards as the driver tells it. */
@DatabaseTest
@VeridgerKind("INT")
class DdlDatabaseTest {
    private static final String TABLE = "ddl_change";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final String INDEX = "ddl_change_ix";

    private ColumnTypes types;
    private DdlSyntax ddl;
    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void connect(DatabaseLease database) throws SQLException {
        types = database.product().columnTypes();
        ddl = database.product().ddl();
        connection = TestSql.connect(database.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
    }

    @AfterEach
    void dropTable() throws SQLException {
        if (connection == null) {
            return;
        }
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private void run(List<String> statements) {
        // The statements are the dialect's own, made from the fixed names of this test.
        for (String statement : statements) {
            jdbc.sql(Objects.requireNonNull(statement)).update();
        }
    }

    private DdlSyntax.Column column(@Untainted String name, @Untainted String definition) {
        return new DdlSyntax.Column(name, definition);
    }

    /** A column as the catalog of a table gives it: with its type apart from its definition. */
    private DdlSyntax.Column current(@Untainted String name, @Untainted String type, @Untainted String rest) {
        return new DdlSyntax.Column(name, type + rest, type);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0079")
    void addedColumnsAreThereAndTheRowThatWasThereTakesTheDefault() throws SQLException {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY)").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (1)").update();

        run(ddl.addColumns(QUALIFIED, List.of(column("note", types.varcharType(32)),
                column("flag", types.booleanType() + " DEFAULT " + types.booleanLiteral(true) + " NOT NULL"))));

        assertEquals(List.of("id", "note", "flag"), List.copyOf(TestTables.columns(connection, TABLE).keySet()));
        assertTrue(TestTables.columns(connection, TABLE).get("note"));
        assertFalse(TestTables.columns(connection, TABLE).get("flag"));
        assertEquals(List.of(true), jdbc.sql("SELECT flag FROM " + QUALIFIED + " WHERE note IS NULL").query((row, _) -> row.getBoolean(1)).list());
    }

    /** On Db2 the table is made anew: the rows, the primary key, the index and the next number of the identity column have to come along. */
    @Test
    @VeridgerCase("CF-TC-INT-0080")
    void aDroppedColumnLeavesTheRowsTheKeysAndTheIdentityNumbersThatWereGivenOut() throws SQLException {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " " + types.identityClause() + " NOT NULL PRIMARY KEY, name " + types.varcharType(32)
                + " NOT NULL, gone " + types.booleanType() + " DEFAULT " + types.booleanLiteral(false) + " NOT NULL)").update();
        jdbc.sql("CREATE INDEX " + INDEX + " ON " + QUALIFIED + " (name)").update();
        for (String name : List.of("a", "b", "c")) {
            jdbc.sql("INSERT INTO " + QUALIFIED + " (name) VALUES (?)").param(name).update();
        }
        jdbc.sql("DELETE FROM " + QUALIFIED + " WHERE name = 'c'").update();
        long past = jdbc.sql("SELECT MAX(id) + 1 FROM " + QUALIFIED).query(Long.class).single();
        long next = ddl.identityNextValueQuery(TestTables.SCHEMA, TABLE, "id")
                .flatMap(query -> jdbc.sql(Objects.requireNonNull(query)).query(Long.class).list().stream().filter(Objects::nonNull).findFirst())
                .map(catalog -> Math.max(catalog, past))
                .orElse(past);

        run(ddl.dropColumns(QUALIFIED, List.of("gone"), List.of(
                        column("id", types.bigintType() + " " + types.identityClause() + " (START WITH " + next + ") NOT NULL"),
                        column("name", types.varcharType(32) + " NOT NULL"),
                        column("gone", types.booleanType() + " DEFAULT " + types.booleanLiteral(false) + " NOT NULL")),
                List.of("ALTER TABLE " + QUALIFIED + " ADD PRIMARY KEY (id)", "CREATE INDEX " + INDEX + " ON " + QUALIFIED + " (name)")));
        jdbc.sql("INSERT INTO " + QUALIFIED + " (name) VALUES ('d')").update();

        assertEquals(List.of("id", "name"), List.copyOf(TestTables.columns(connection, TABLE).keySet()));
        assertEquals(List.of("a", "b", "d"), jdbc.sql("SELECT name FROM " + QUALIFIED + " ORDER BY id").query(String.class).list());
        long given = jdbc.sql("SELECT id FROM " + QUALIFIED + " WHERE name = 'd'").query(Long.class).single();
        assertTrue(given > 3, "the number of the removed row is not given out again: " + given);
        assertEquals(List.of(INDEX), TestTables.plainIndexes(connection, TABLE));
        assertEquals(List.of("id"), primaryKey());
    }

    private List<String> primaryKey() throws SQLException {
        var metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        String schema = TestTables.stored(metadata, TestTables.SCHEMA);
        List<String> key = new ArrayList<>();
        try (ResultSet rows = metadata.getPrimaryKeys(schemas ? connection.getCatalog() : schema, schemas ? schema : null, TestTables.stored(metadata, TABLE))) {
            while (rows.next()) {
                key.add(rows.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
            }
        }
        return key;
    }

    @Test
    @VeridgerCase("CF-TC-INT-0081")
    void aColumnSetNotNullRefusesNullAndKeepsTheRowsAndTheIndex() throws SQLException {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, name " + types.varcharType(32) + " NOT NULL, note "
                + types.varcharType(32) + ")").update();
        jdbc.sql("CREATE INDEX " + INDEX + " ON " + QUALIFIED + " (name)").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, name, note) VALUES (1, 'a', 'kept')").update();

        run(ddl.setNotNull(QUALIFIED, "note", List.of(current("id", types.bigintType(), " NOT NULL"), current("name", types.varcharType(32), " NOT NULL"),
                        current("note", types.varcharType(32), "")),
                List.of("ALTER TABLE " + QUALIFIED + " ADD PRIMARY KEY (id)", "CREATE INDEX " + INDEX + " ON " + QUALIFIED + " (name)")));

        assertFalse(TestTables.columns(connection, TABLE).get("note"));
        assertFalse(TestTables.columns(connection, TABLE).get("name"));
        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> jdbc.sql("INSERT INTO " + QUALIFIED + " (id, name) VALUES (2, 'b')").update());
        assertEquals(List.of("kept"), jdbc.sql("SELECT note FROM " + QUALIFIED).query(String.class).list());
        assertEquals(List.of(INDEX), TestTables.plainIndexes(connection, TABLE));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0082")
    void aDroppedIndexIsGone() throws SQLException {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, name " + types.varcharType(32) + ")").update();
        jdbc.sql("CREATE INDEX " + INDEX + " ON " + QUALIFIED + " (name)").update();
        assertEquals(List.of(INDEX), TestTables.plainIndexes(connection, TABLE));

        jdbc.sql(ddl.dropIndex(TestTables.SCHEMA, TABLE, INDEX)).update();

        assertTrue(TestTables.plainIndexes(connection, TABLE).isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0083")
    void theCheckOfATableIsListedWithItsTable() throws SQLException {
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (amount INTEGER NOT NULL, CONSTRAINT ddl_change_ck CHECK (amount > 0))").update();
        List<String> found = new ArrayList<>();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(ddl.checksQuery(TestTables.SCHEMA))) {
            while (rows.next()) {
                String table = rows.getString(1);
                String constraint = rows.getString(2);
                if (constraint.equalsIgnoreCase("ddl_change_ck")) {
                    found.add(table.toLowerCase(Locale.ROOT));
                }
            }
        }

        assertEquals(List.of(TABLE), found);
        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> jdbc.sql("INSERT INTO " + QUALIFIED + " (amount) VALUES (0)").update());
    }

    // TODO-CASE checks of the same name on two tables are each listed once, with their own table and condition
    @Test
    void checksOfOneNameOnTwoTablesAreListedWithTheirOwnTableAndCondition(DatabaseLease database) throws SQLException {
        // PostgreSQL and MariaDB name a check within its table; the others within the schema.
        boolean perTable = database.product() == DatabaseProduct.POSTGRESQL || database.product() == DatabaseProduct.MARIADB;
        String second = TABLE + "_second";
        String firstName = "ddl_change_ck";
        String secondName = perTable ? firstName : "ddl_change_second_ck";
        TestTables.drop(connection, second);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (amount INTEGER NOT NULL, CONSTRAINT " + firstName + " CHECK (amount > 111))").update();
        jdbc.sql("CREATE TABLE " + TestTables.SCHEMA + "." + second + " (amount INTEGER NOT NULL, CONSTRAINT " + secondName + " CHECK (amount > 222))").update();
        try {
            List<String> found = new ArrayList<>();
            try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(ddl.checksQuery(TestTables.SCHEMA))) {
                while (rows.next()) {
                    String table = rows.getString(1).toLowerCase(Locale.ROOT);
                    String constraint = rows.getString(2).toLowerCase(Locale.ROOT);
                    String condition = rows.getString(3);
                    if (constraint.equals(firstName) || constraint.equals(secondName)) {
                        found.add(table + " " + (condition.contains("111") ? "111" : condition.contains("222") ? "222" : condition));
                    }
                }
            }
            Collections.sort(found);
            assertEquals(List.of(TABLE + " 111", second + " 222"), found);
        } finally {
            TestTables.drop(connection, second);
        }
    }

    // TODO-CASE an expression default with quotes and backslashes, read from the catalog where a column change needs it, is the same default after the change
    @Test
    void anExpressionDefaultReadFromTheCatalogStaysTheSameDefault(DatabaseLease database) throws SQLException {
        Optional<String> query = ddl.columnDefaultsQuery(TestTables.SCHEMA, TABLE);
        if (query.isEmpty()) {
            assertFalse(database.product() == DatabaseProduct.MYSQL || database.product() == DatabaseProduct.MARIADB, "these two products read defaults from their catalog");
            return;
        }
        String type = types.varcharType(64);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL, note " + type + " DEFAULT (CONCAT('it''s ', 'a\\\\b', ' \"q\" ', '\\n')))").update();
        String text = null;
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(query.get())) {
            while (rows.next()) {
                if (rows.getString(1).equalsIgnoreCase("note")) {
                    text = rows.getString(2);
                }
            }
        }
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (1)").update();

        run(ddl.setNotNull(QUALIFIED, "note", List.of(new DdlSyntax.Column("note", type + " DEFAULT " + Objects.requireNonNull(text), type)), List.of()));
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (2)").update();

        List<String> notes = jdbc.sql("SELECT note FROM " + QUALIFIED + " ORDER BY id").query(String.class).list();
        assertEquals(List.of("it's a\\b \"q\" \n", "it's a\\b \"q\" \n"), notes);
    }

    /** {@link DdlSyntax#ddlCommitsImmediately} says what a rollback after a DDL statement leaves behind. */
    @Test
    @VeridgerCase("CF-TC-INT-0084")
    void aRollbackAfterADdlStatementUndoesWhatTheDialectSaysItDoes() throws SQLException {
        String second = TABLE + "_second";
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL)").update();
        TestTables.drop(connection, second);
        Throwable failure = null;
        SQLException cleanupFailure = null;
        try {
            connection.setAutoCommit(false);
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (1)").update();
            jdbc.sql("CREATE TABLE " + TestTables.SCHEMA + "." + second + " (id INTEGER)").update();
            connection.rollback();
            connection.setAutoCommit(true);

            long expected = ddl.ddlCommitsImmediately() ? 1 : 0;
            assertEquals(expected, jdbc.sql("SELECT COUNT(*) FROM " + QUALIFIED).query(Long.class).single());
            assertEquals(ddl.ddlCommitsImmediately(), new io.github.jaeseongs95.commons.migration.SchemaMetadata(connection, TestTables.SCHEMA).hasTable(second));
        } catch (Throwable thrown) {
            failure = thrown;
            throw thrown;
        } finally {
            try {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                    connection.setAutoCommit(true);
                }
            } catch (SQLException cleanup) {
                if (failure != null) {
                    failure.addSuppressed(cleanup);
                } else {
                    cleanupFailure = cleanup;
                }
            }
            try {
                TestTables.drop(connection, second);
            } catch (SQLException dropFailed) {
                if (failure != null) {
                    failure.addSuppressed(dropFailed);
                } else if (cleanupFailure != null) {
                    cleanupFailure.addSuppressed(dropFailed);
                } else {
                    cleanupFailure = dropFailed;
                }
            }
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }
}
