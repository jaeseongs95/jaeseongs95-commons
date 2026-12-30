// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.database.content.StoredValues;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestDatabase;

/** The statements that stand for {@code ON CONFLICT} and {@code MERGE}, on a table with a key of three columns, made for each test on the database of the run and dropped after it. */
@DatabaseTest
@VeridgerKind("INT")
class SqlMergeTest {
    private static final String TABLE = "sql_merge_receipt";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 3, 4, 5, 6, 7);
    private static final Row OTHER = new Row("other", "o".repeat(64), "other", FIRST);

    private record Row(String operationKey, String requestDigest, String response, LocalDateTime createdAt) {
    }

    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void anotherRowOfTheSameToolAndScope() throws SQLException {
        connection = TestDatabase.connect();
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = JdbcClient.create(new SingleConnectionDataSource(connection, true));
        ColumnTypes types = TestDatabase.product().columnTypes();
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (tool " + types.textType(64) + " NOT NULL, scope " + types.textType(128) + " NOT NULL, operation_key " + types.textType(128)
                + " NOT NULL, request_digest " + types.textType(64) + " NOT NULL, response " + types.longTextType() + ", created_at " + types.timestampType()
                + " NOT NULL, PRIMARY KEY (tool, scope, operation_key))").update();
        connection.setAutoCommit(false);
        merge(OTHER).upsert(jdbc, UnaryOperator.identity());
    }

    @AfterEach
    void close() throws SQLException {
        if (connection == null) {
            return;
        }
        try (Connection closed = connection) {
            if (!closed.getAutoCommit()) {
                closed.rollback();
                closed.setAutoCommit(true);
            }
            TestTables.drop(closed, TABLE);
        }
    }

    private static SqlMerge key(String key) {
        return SqlMerge.into(QUALIFIED).key("tool", "t").key("scope", "s").key("operation_key", key);
    }

    private static SqlMerge merge(Row row) {
        return key(row.operationKey()).set("request_digest", row.requestDigest()).set("response", row.response()).insertOnly("created_at", row.createdAt());
    }

    private static Row row(String digest, String response, LocalDateTime createdAt) {
        return new Row("key", digest.repeat(64), response, createdAt);
    }

    private List<Row> rows() {
        return jdbc.sql("SELECT operation_key, request_digest, response, created_at FROM " + QUALIFIED + " WHERE tool = 't' ORDER BY operation_key").query(Row.class).list();
    }

    @Test
    @VeridgerCase("CF-TC-INT-0001")
    void anUpsertInsertsTheMissingRowAndThenUpdatesOnlyThatRowAndNotWhatIsForTheInsertAlone() {
        assertEquals(1, merge(row("a", "first", FIRST)).upsert(jdbc, UnaryOperator.identity()));
        assertEquals(List.of(row("a", "first", FIRST), OTHER), rows());
        assertEquals(1, merge(row("b", "second", FIRST.plusDays(1))).upsert(jdbc, UnaryOperator.identity()));
        assertEquals(List.of(row("b", "second", FIRST), OTHER), rows());
    }

    @Test
    void anIdempotentReUpsertWithSameValuesAndStoredValuesBindSucceeds() {
        Row same = row("a", null, FIRST);
        assertEquals(1, merge(same).upsert(jdbc, StoredValues::bind));
        assertEquals(List.of(same, OTHER), rows());
        // Re-upserting the exact same values must not be mistaken for a missing row.
        merge(same).upsert(jdbc, StoredValues::bind);
        assertEquals(List.of(same, OTHER), rows());
    }

    @Test
    void anInsertIfAbsentLeavesTheRowThatIsThere() {
        assertEquals(1, merge(row("a", "first", FIRST)).insertIfAbsent(jdbc, UnaryOperator.identity()));
        assertEquals(0, merge(row("b", "second", FIRST.plusDays(1))).insertIfAbsent(jdbc, UnaryOperator.identity()));
        assertEquals(List.of(row("a", "first", FIRST), OTHER), rows());
    }

    @Test
    void anUpsertWithNothingToUpdateLeavesTheRowThatIsThere() {
        assertEquals(0, key("other").insertOnly("created_at", FIRST.plusDays(1)).upsert(jdbc, UnaryOperator.identity()));
        assertEquals(List.of(OTHER), rows());
    }
}
