// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.Overlap;
import io.github.jaeseongs95.commons.test.database.TestDatabase;

/** Two {@link SqlMerge} upserts of one new key at once: the database keeps one row, and the second call either updates it or is told the key is taken. */
@DatabaseTest
class ConcurrentUpsertDatabaseTest {
    private static final String TABLE = "concurrent_upsert";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;

    @BeforeEach
    void makeTable() throws SQLException {
        try (Connection connection = TestDatabase.connect()) {
            TestTables.ensureSchema(connection);
            TestTables.drop(connection, TABLE);
            String text = TestDatabase.product().columnTypes().varcharType(32);
            TestTables.execute(connection, "CREATE TABLE " + QUALIFIED + " (name " + text + " NOT NULL PRIMARY KEY, content " + text + " NOT NULL)");
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection connection = TestDatabase.connect()) {
            TestTables.drop(connection, TABLE);
        }
    }

    private static int upsert(JdbcClient jdbc, String content) {
        return SqlMerge.into(QUALIFIED).key("name", "same").set("content", content).upsert(jdbc, UnaryOperator.identity());
    }

    @Test
    void twoFirstWritesOfOneKeyLeaveOneRow() throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(TestDatabase.pool());
        JdbcTemplate template = new JdbcTemplate(TestDatabase.pool());
        template.setExceptionTranslator(SqlErrors.translator(TestDatabase.pool()));
        JdbcClient jdbc = JdbcClient.create(template);

        Overlap<Integer, Integer> outcome = Overlap.of(manager, TestDatabase.pool(), () -> upsert(jdbc, "first"),
                () -> new TransactionTemplate(manager).execute(_ -> upsert(jdbc, "second")));

        assertEquals(1, outcome.first());
        String kept = "second";
        if (outcome.failure() != null) {
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, assertInstanceOf(DatabaseException.class, outcome.failure()).code());
            kept = "first";
        }
        assertEquals(List.of(kept), jdbc.sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }
}
