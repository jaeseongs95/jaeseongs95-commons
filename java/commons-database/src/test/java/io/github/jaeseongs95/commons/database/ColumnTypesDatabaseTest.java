// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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

    private record Row(long id, @Nullable String code, @Nullable String title, @Nullable String body, @Nullable Boolean flag, @Nullable LocalDateTime madeAt, @Nullable Long amount) {
    }

    private Connection connection;
    private JdbcClient jdbc;
    private DatabaseLease lease;
    private ColumnTypes types;

    @BeforeEach
    void makeTable(DatabaseLease database) throws SQLException {
        lease = database;
        types = database.product().columnTypes();
        connection = TestSql.connect(database.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, code " + types.varcharType(LENGTH) + ", title "
                + types.nvarcharType(LENGTH) + ", body " + types.clobType() + ", flag " + types.booleanType() + ", made_at " + types.timestampType() + ", amount "
                + types.bigintType() + ")").update();
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private void insert(Row row) {
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, code, title, body, flag, made_at, amount) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .param(row.id()).param(row.code()).param(row.title()).param(row.body()).param(row.flag()).param(row.madeAt()).param(row.amount()).update();
    }

    private List<Row> rows() {
        return jdbc.sql("SELECT id, code, title, body, flag, made_at, amount FROM " + QUALIFIED + " ORDER BY id").query(Row.class).stream().map(Objects::<Row>requireNonNull).toList();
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
    @VeridgerCase("CF-TC-INT-0072")
    void surrogatePairsAcross8kStreamBoundariesRoundTripViaClobAndReaderBindings() throws SQLException {
        // Place a surrogate pair straddling the 8192-char boundary (indices 8191..8192) inside a >32766-char text and a >4000-char text.
        String longWithBoundaryEmoji = "a".repeat(8191) + "😀" + "b".repeat(30_000);
        String mediumWithBoundaryEmoji = "c".repeat(8191) + "😀" + "d".repeat(500);

        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, body) VALUES (?, ?)")
                .params(10L, longWithBoundaryEmoji).update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, body) VALUES (?, ?)")
                .params(11L, mediumWithBoundaryEmoji).update();

        assertEquals(longWithBoundaryEmoji, jdbc.sql("SELECT body FROM " + QUALIFIED + " WHERE id = 10").query(String.class).single());
        assertEquals(mediumWithBoundaryEmoji, jdbc.sql("SELECT body FROM " + QUALIFIED + " WHERE id = 11").query(String.class).single());

        // On Oracle, EmptyTextAsNullDataSource(longTextAsClob=true) intercepts CLOB/Reader/CharSequence bindings and materializes
        // temporary Clobs safely across 8K buffer boundaries (MariaDB Connector/J 4.0.0 ReaderCodec splits UTF-16 surrogates at 4096 chars).
        if (lease.product() == DatabaseProduct.ORACLE) {
            jdbc.sql("INSERT INTO " + QUALIFIED + " (id, body) VALUES (?, ?)")
                    .params(12L, new SqlParameterValue(Types.CLOB, longWithBoundaryEmoji)).update();
            try (PreparedStatement ps = connection.prepareStatement("INSERT INTO " + QUALIFIED + " (id, body) VALUES (?, ?)")) {
                ps.setLong(1, 13L);
                ps.setCharacterStream(2, new StringReader(longWithBoundaryEmoji), longWithBoundaryEmoji.length());
                ps.executeUpdate();
                ps.setLong(1, 14L);
                ps.setClob(2, new StringReader(longWithBoundaryEmoji));
                ps.executeUpdate();
                ps.setLong(1, 15L);
                ps.setObject(2, new StringBuilder(longWithBoundaryEmoji), Types.CLOB, 0);
                ps.executeUpdate();
            }
            assertEquals(longWithBoundaryEmoji, jdbc.sql("SELECT body FROM " + QUALIFIED + " WHERE id = 12").query(String.class).single());
            assertEquals(longWithBoundaryEmoji, jdbc.sql("SELECT body FROM " + QUALIFIED + " WHERE id = 13").query(String.class).single());
            assertEquals(longWithBoundaryEmoji, jdbc.sql("SELECT body FROM " + QUALIFIED + " WHERE id = 14").query(String.class).single());
            assertEquals(longWithBoundaryEmoji, jdbc.sql("SELECT body FROM " + QUALIFIED + " WHERE id = 15").query(String.class).single());
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0003")
    void aTextPastTheLengthOfItsColumnIsAnInvalidInput() {
        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> insert(new Row(1, "123456789", null, null, null, null, null)));
        TestTables.assertRefused(DatabaseFailure.INVALID_INPUT, () -> insert(new Row(2, null, "123456789", null, null, null, null)));
        assertTrue(rows().isEmpty(), "nothing is cut to fit");
    }

    @Test
    @VeridgerCase("CF-TC-INT-0073")
    void theBooleanLiteralsAreTheDefaultsTheyName() throws SQLException {
        TestTables.drop(connection, TABLE);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, enabled " + types.booleanType() + " DEFAULT "
                + types.booleanLiteral(true) + " NOT NULL, hidden " + types.booleanType() + " DEFAULT " + types.booleanLiteral(false) + " NOT NULL)").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id) VALUES (1)").update();

        assertEquals(List.of(List.of(true, false)),
                jdbc.sql("SELECT enabled, hidden FROM " + QUALIFIED).query((row, _) -> List.of(row.getBoolean(1), row.getBoolean(2))).list());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0074")
    void anIdentityColumnCountsOnPastARowThatBroughtItsOwnNumber() throws SQLException {
        TestTables.drop(connection, TABLE);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " " + types.identityClause() + " NOT NULL PRIMARY KEY, code " + types.varcharType(LENGTH) + ")").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (code) VALUES ('a')").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (code) VALUES ('b')").update();
        ConnectedDialect database = new ConnectedDialect(lease.owner());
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

    @Test
    @VeridgerCase("CF-TC-INT-0006")
    void allThirteenColumnTypesRoundTripOnActiveDatabase() throws SQLException {
        TestTables.drop(connection, TABLE);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " ("
                + "id " + types.bigintType() + " NOT NULL PRIMARY KEY, "
                + "flag " + types.booleanType() + ", "
                + "sm " + types.smallintType() + ", "
                + "iv " + types.integerType() + ", "
                + "decv " + types.decimalType(10, 2) + ", "
                + "ch " + types.charType(4) + ", "
                + "vc " + types.varcharType(16) + ", "
                + "nvc " + types.nvarcharType(16) + ", "
                + "cl " + types.clobType() + ", "
                + "dt " + types.dateType() + ", "
                + "ts " + types.timestampType() + ", "
                + "vb " + types.varbinaryType(16) + ", "
                + "bl " + types.blobType()
                + ")").update();

        byte[] raw = {1, 2, 3, 4, (byte) 0xFF};
        LocalDate date = LocalDate.of(2026, 5, 19);
        LocalDateTime ts = LocalDateTime.of(2026, 5, 19, 12, 34, 56, 789_000_000);
        BigDecimal dec = new BigDecimal("12345678.90");

        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, flag, sm, iv, decv, ch, vc, nvc, cl, dt, ts, vb, bl) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(1L, true, (short) 32000, 1_234_567, dec, "AB", "hello", "한글😀", "long-clob", date, ts, raw, raw)
                .update();

        jdbc.sql("SELECT flag, sm, iv, decv, ch, vc, nvc, cl, dt, ts, vb, bl FROM " + QUALIFIED + " WHERE id = 1")
                .query((row, _) -> {
                    assertTrue(row.getBoolean(1));
                    assertEquals((short) 32000, row.getShort(2));
                    assertEquals(1_234_567, row.getInt(3));
                    assertEquals(0, dec.compareTo(row.getBigDecimal(4)));
                    assertEquals("AB", row.getString(5).stripTrailing());
                    assertEquals("hello", row.getString(6));
                    assertEquals("한글😀", row.getString(7));
                    assertEquals("long-clob", row.getString(8));
                    assertEquals(date, row.getDate(9).toLocalDate());
                    assertEquals(ts, row.getTimestamp(10).toLocalDateTime());
                    Assertions.assertArrayEquals(raw, row.getBytes(11));
                    Assertions.assertArrayEquals(raw, row.getBytes(12));
                    return Boolean.TRUE;
                }).single();
    }
}
