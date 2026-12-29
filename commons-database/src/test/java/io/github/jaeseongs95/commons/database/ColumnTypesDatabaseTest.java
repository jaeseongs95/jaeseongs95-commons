// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestDatabase;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Every column type of {@link ColumnTypes} on the database of the run: what is written is what is read back, and what is past a bound is refused. */
@VeridgerKind("INT")
@DatabaseTest
class ColumnTypesDatabaseTest {
    private static final String TABLE = "column_types";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final int LENGTH = 8;
    /** Eight UTF-16 units: four Korean syllables, an emoji of two units and two letters. */
    private static final String PERSON = "한글제목😀ab";
    /** 100,000 UTF-16 units, past what a VARCHAR of any product holds. */
    private static final String LONG_TEXT = "가😀 x".repeat(20_000);

    private record Row(long id, String code, String title, String body, Boolean flag, LocalDateTime madeAt, Long amount) {
    }

    private Connection connection;
    private JdbcClient jdbc;
    private final ColumnTypes types = TestDatabase.product().columnTypes();

    @BeforeEach
    void makeTable() throws SQLException {
        connection = TestDatabase.connect();
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, code " + types.textType(LENGTH) + ", title "
                + types.personTextType(LENGTH) + ", body " + types.longTextType() + ", flag " + types.booleanType() + ", made_at " + types.timestampType() + ", amount "
                + types.bigintType() + ")").update();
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

    private void insert(Row row) {
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, code, title, body, flag, made_at, amount) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(row.id(), row.code(), row.title(), row.body(), row.flag(), row.madeAt(), row.amount()).update();
    }

    private List<Row> rows() {
        return jdbc.sql("SELECT id, code, title, body, flag, made_at, amount FROM " + QUALIFIED + " ORDER BY id").query(Row.class).list();
    }

    @Test
    @VeridgerCase("CF-TC-INT-0002")
    void theValuesAtTheBoundsOfEachTypeAreReadBackAsTheyWereWritten() {
        List<Row> written = List.of(
                new Row(1, "ABCDEFGH", PERSON, LONG_TEXT, true, LocalDateTime.of(2026, 3, 4, 5, 6, 7, 123_000_000), Long.MAX_VALUE),
                new Row(2, "  a  ", "  b  ", " ", false, LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_000_000), Long.MIN_VALUE),
                new Row(3, null, null, null, null, null, null),
                new Row(4, "z", "😀😀😀😀", "한글", true, LocalDateTime.of(1900, 1, 1, 0, 0, 0, 1_000_000), 0L));
        written.forEach(this::insert);

        assertEquals(written, rows());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0003")
    void aTextPastTheLengthOfItsColumnIsAnInvalidInput() {
        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> insert(new Row(1, "123456789", null, null, null, null, null)));
        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> insert(new Row(2, null, "123456789", null, null, null, null)));
        assertTrue(rows().isEmpty(), "nothing is cut to fit");
    }

    @Test
    void theBooleanLiteralsAreTheDefaultsTheyName() throws SQLException {
        TestTables.drop(connection, TABLE);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, enabled " + types.booleanType() + " DEFAULT "
                + types.booleanLiteral(true) + " NOT NULL, hidden " + types.booleanType() + " DEFAULT " + types.booleanLiteral(false) + " NOT NULL)").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (1)").update();

        assertEquals(List.of(List.of(true, false)),
                jdbc.sql("SELECT enabled, hidden FROM " + QUALIFIED).query((row, _) -> List.of(row.getBoolean(1), row.getBoolean(2))).list());
    }

    @Test
    void anIdentityColumnCountsOnPastARowThatBroughtItsOwnNumber() throws SQLException {
        TestTables.drop(connection, TABLE);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " " + types.identityClause() + " NOT NULL PRIMARY KEY, code " + types.textType(LENGTH) + ")").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (code) VALUES ('a')").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (code) VALUES ('b')").update();
        ConnectedDialect database = new ConnectedDialect(TestDatabase.pool());
        try {
            // A session setting, run as a plain statement (DdlSyntax.identityInsert).
            for (String sql : database.identityInsert(QUALIFIED, true).stream().toList()) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id, code) VALUES (100, 'own')").update();
        } finally {
            for (String sql : database.identityInsert(QUALIFIED, false).stream().toList()) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
            }
        }
        database.identityRestart(QUALIFIED, "id", 101).ifPresent(sql -> jdbc.sql(sql).update());
        jdbc.sql("INSERT INTO " + QUALIFIED + " (code) VALUES ('c')").update();

        assertEquals(List.of(1L, 2L, 100L, 101L), jdbc.sql("SELECT id FROM " + QUALIFIED + " ORDER BY id").query(Long.class).list());
    }
}
