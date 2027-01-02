// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** {@link RowLocks#lockedSelect} holds the rows it read until its transaction ends: another connection waits, as the database itself says ({@link io.github.jaeseongs95.commons.test.database.LockWaits}). */
@DatabaseTest
@VeridgerKind("INT")
class RowLocksDatabaseTest {
    private static final String TABLE = "row_locks";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(60);

    private DatabaseLease lease;
    private ConnectedDialect database;

    @BeforeEach
    void twoRows(DatabaseLease leased) throws SQLException {
        lease = leased;
        database = new ConnectedDialect(leased.owner());
        ColumnTypes types = leased.product().columnTypes();
        try (Connection connection = TestSql.connect(leased.owner())) {
            TestTables.ensureSchema(connection);
            TestTables.drop(connection, TABLE);
            TestTables.execute(connection, "CREATE TABLE " + QUALIFIED + " (id " + types.bigintType() + " NOT NULL PRIMARY KEY, amount " + types.bigintType() + " NOT NULL)");
            TestTables.execute(connection, "INSERT INTO " + QUALIFIED + " (id, amount) VALUES (1, 0)");
            TestTables.execute(connection, "INSERT INTO " + QUALIFIED + " (id, amount) VALUES (2, 0)");
        }
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            TestTables.drop(connection, TABLE);
        }
    }

    private static List<Long> amounts(Connection connection, @Untainted String sql) throws SQLException {
        List<Long> amounts = new ArrayList<>();
        try (Statement statement = connection.createStatement()) {
            statement.setQueryTimeout((int) LIMIT.toSeconds() * 2);
            try (ResultSet rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    amounts.add(rows.getLong("amount"));
                }
            }
        }
        return amounts;
    }

    @Test
    @VeridgerCase("CF-TC-INT-0088")
    void aWriterOfALockedRowWaitsForTheCommitAndWritesOnTopOfIt() throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor(); Connection holder = TestSql.connect(lease.owner())) {
            holder.setAutoCommit(false);
            Future<Integer> writer;
            try {
                assertEquals(List.of(0L), amounts(holder, database.lockedSelect("id, amount", QUALIFIED, "WHERE id = 1")));
                writer = pool.submit(() -> {
                    try (Connection other = TestSql.connect(lease.owner()); Statement statement = other.createStatement()) {
                        return statement.executeUpdate("UPDATE " + QUALIFIED + " SET amount = amount + 1 WHERE id = 1");
                    }
                });
                lease.lockWaits().awaitBlockedBy(lease.lockWaits().backendOf(holder), 1, LIMIT);
                assertFalse(writer.isDone());
                TestTables.execute(holder, "UPDATE " + QUALIFIED + " SET amount = 10 WHERE id = 1");
                holder.commit();
            } finally {
                holder.rollback();
            }
            assertEquals(1, writer.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            holder.setAutoCommit(true);
            assertEquals(List.of(11L), amounts(holder, "SELECT amount FROM " + QUALIFIED + " WHERE id = 1"));
        }
    }

    /** Every row of an ordered locked read is held, and a second locked read of one of them waits and then reads what the first one committed. */
    @Test
    @VeridgerCase("CF-TC-INT-0089")
    void aSecondLockedReadWaitsForEveryRowOfAnOrderedOne() throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor(); Connection holder = TestSql.connect(lease.owner())) {
            holder.setAutoCommit(false);
            Future<List<Long>> reader;
            try {
                assertEquals(List.of(0L, 0L), amounts(holder, database.lockedSelect("id, amount", QUALIFIED, "WHERE id IN (1, 2) ORDER BY id")));
                reader = pool.submit(() -> {
                    try (Connection other = TestSql.connect(lease.owner())) {
                        other.setAutoCommit(false);
                        try {
                            return amounts(other, database.lockedSelect("id, amount", QUALIFIED, "WHERE id = 2"));
                        } finally {
                            other.rollback();
                        }
                    }
                });
                lease.lockWaits().awaitBlockedBy(lease.lockWaits().backendOf(holder), 1, LIMIT);
                assertFalse(reader.isDone());
                TestTables.execute(holder, "UPDATE " + QUALIFIED + " SET amount = 7 WHERE id = 2");
                holder.commit();
            } finally {
                holder.rollback();
            }
            assertEquals(List.of(7L), reader.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
    }
}
