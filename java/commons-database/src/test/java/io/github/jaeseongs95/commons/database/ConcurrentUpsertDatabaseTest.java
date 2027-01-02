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
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import java.time.Duration;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.Overlap;

/** Two {@link SqlMerge} upserts of one new key at once: the database keeps one row, and the second call either updates it or is told the key is taken. */
@DatabaseTest
class ConcurrentUpsertDatabaseTest {
    private static final String TABLE = "concurrent_upsert";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;

    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(120);

    private DatabaseLease lease;

    @BeforeEach
    void makeTable(DatabaseLease database) throws SQLException {
        lease = database;
        try (Connection connection = TestSql.connect(database.owner())) {
            TestTables.ensureSchema(connection);
            TestTables.drop(connection, TABLE);
            String text = database.product().columnTypes().varcharType(32);
            TestTables.execute(connection, "CREATE TABLE " + QUALIFIED + " (name " + text + " NOT NULL PRIMARY KEY, content " + text + " NOT NULL)");
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            TestTables.drop(connection, TABLE);
        }
    }

    private SqlMerge merge(String name, String content) {
        return SqlMerge.into(lease.product(), QUALIFIED).key("name", name).set("content", content);
    }

    private int upsert(String content) {
        return merge("same", content).upsert(lease.owner(), UnaryOperator.identity());
    }

    @Test
    void twoFirstWritesOfOneKeyLeaveOneRow() throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(lease.owner());
        JdbcTemplate template = TestSql.template(lease.owner());
        template.setExceptionTranslator(SqlErrors.translator(lease.owner()));
        JdbcClient jdbc = JdbcClient.create(template);

        Overlap<Integer, Integer> outcome = Overlap.of(lease.lockWaits(), manager, lease.owner(), LIMIT, () -> upsert("first"),
                () -> new TransactionTemplate(manager).execute(_ -> upsert("second")));

        assertEquals(1, outcome.first());
        String kept = "second";
        if (outcome.failure() != null) {
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, assertInstanceOf(DatabaseException.class, outcome.failure()).code());
            kept = "first";
        }
        assertEquals(List.of(kept), jdbc.sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    private JdbcClient client() {
        return TestSql.client(lease.owner());
    }

    private <T> Overlap<T, T> overlap(Callable<T> first, Callable<T> second) throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(lease.owner());
        return Overlap.of(lease.lockWaits(), manager, lease.owner(), LIMIT, first, () -> new TransactionTemplate(manager).execute(_ -> {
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
        Overlap<Boolean, Boolean> outcome = overlap(() -> merge("same", "first").insertIfAbsent(lease.owner(), UnaryOperator.identity()),
                () -> merge("same", "second").insertIfAbsent(lease.owner(), UnaryOperator.identity()));

        assertNull(outcome.failure());
        assertTrue(outcome.first());
        assertEquals(Boolean.FALSE, outcome.second());
        assertEquals(List.of("first"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    // TODO-CASE a conflict on a unique key other than the one named is thrown as it is
    @Test
    void aConflictOnAnotherUniqueKeyIsThrownAsItIs() throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            TestTables.execute(connection, "CREATE UNIQUE INDEX " + TABLE + "_content ON " + QUALIFIED + " (content)");
        }
        TransactionTemplate transaction = new TransactionTemplate(new DatabaseTransactionManager(lease.owner()));
        transaction.executeWithoutResult(_ -> merge("a", "taken").upsert(lease.owner(), UnaryOperator.identity()));

        for (boolean upsert : new boolean[] {true, false}) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> transaction.executeWithoutResult(_ -> {
                if (upsert) {
                    merge("b", "taken").upsert(lease.owner(), UnaryOperator.identity());
                } else {
                    merge("b", "taken").insertIfAbsent(lease.owner(), UnaryOperator.identity());
                }
            }));
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, refused.code());
        }
        assertEquals(List.of("a"), client().sql("SELECT name FROM " + QUALIFIED).query(String.class).list());
    }
}
