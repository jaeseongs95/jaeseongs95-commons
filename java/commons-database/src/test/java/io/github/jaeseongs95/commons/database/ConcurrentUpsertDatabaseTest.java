// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;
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

    private static SqlMerge merge(String name, String content) {
        return SqlMerge.into(TestDatabase.product(), QUALIFIED).key("name", name).set("content", content);
    }

    private static int upsert(String content) {
        return merge("same", content).upsert(TestDatabase.pool(), UnaryOperator.identity());
    }

    @Test
    void twoFirstWritesOfOneKeyLeaveOneRow() throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(TestDatabase.pool());
        JdbcTemplate template = new JdbcTemplate(TestDatabase.pool());
        template.setExceptionTranslator(SqlErrors.translator(TestDatabase.pool()));
        JdbcClient jdbc = JdbcClient.create(template);

        Overlap<Integer, Integer> outcome = Overlap.of(manager, TestDatabase.pool(), () -> upsert("first"),
                () -> new TransactionTemplate(manager).execute(_ -> upsert("second")));

        assertEquals(1, outcome.first());
        String kept = "second";
        if (outcome.failure() != null) {
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, assertInstanceOf(DatabaseException.class, outcome.failure()).code());
            kept = "first";
        }
        assertEquals(List.of(kept), jdbc.sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    private static JdbcClient client() {
        return JdbcClient.create(new JdbcTemplate(TestDatabase.pool()));
    }

    private static <T> Overlap<T, T> overlap(Callable<T> first, Callable<T> second) throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(TestDatabase.pool());
        return Overlap.of(manager, TestDatabase.pool(), first, () -> new TransactionTemplate(manager).execute(_ -> {
            try {
                return second.call();
            } catch (DatabaseException refused) {
                throw refused;
            } catch (Exception unexpected) {
                throw new IllegalStateException(unexpected);
            }
        }));
    }

    // TODO-CASE two first upserts of one key at once both succeed on every product and the later one's value stays
    @Test
    void theSecondOfTwoFirstUpsertsUpdatesTheRowOfTheFirst() throws Exception {
        Overlap<Integer, Integer> outcome = overlap(() -> upsert("first"), () -> upsert("second"));

        assertNull(outcome.failure());
        assertEquals(1, outcome.first());
        assertEquals(1, outcome.second());
        assertEquals(List.of("second"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    // TODO-CASE two inserts-if-absent of one key at once: the first writes, the second is told the row is there
    @Test
    void theSecondOfTwoInsertsIfAbsentLeavesTheRowOfTheFirst() throws Exception {
        Overlap<Boolean, Boolean> outcome = overlap(() -> merge("same", "first").insertIfAbsent(TestDatabase.pool(), UnaryOperator.identity()),
                () -> merge("same", "second").insertIfAbsent(TestDatabase.pool(), UnaryOperator.identity()));

        assertNull(outcome.failure());
        assertTrue(outcome.first());
        assertEquals(Boolean.FALSE, outcome.second());
        assertEquals(List.of("first"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    // TODO-CASE a conflict on a unique key other than the one named is thrown as it is
    @Test
    void aConflictOnAnotherUniqueKeyIsThrownAsItIs() throws SQLException {
        try (Connection connection = TestDatabase.connect()) {
            TestTables.execute(connection, "CREATE UNIQUE INDEX " + TABLE + "_content ON " + QUALIFIED + " (content)");
        }
        TransactionTemplate transaction = new TransactionTemplate(new DatabaseTransactionManager(TestDatabase.pool()));
        transaction.executeWithoutResult(_ -> merge("a", "taken").upsert(TestDatabase.pool(), UnaryOperator.identity()));

        for (boolean upsert : new boolean[] {true, false}) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> transaction.executeWithoutResult(_ -> {
                if (upsert) {
                    merge("b", "taken").upsert(TestDatabase.pool(), UnaryOperator.identity());
                } else {
                    merge("b", "taken").insertIfAbsent(TestDatabase.pool(), UnaryOperator.identity());
                }
            }));
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, refused.code());
        }
        assertEquals(List.of("a"), client().sql("SELECT name FROM " + QUALIFIED).query(String.class).list());
    }
}
