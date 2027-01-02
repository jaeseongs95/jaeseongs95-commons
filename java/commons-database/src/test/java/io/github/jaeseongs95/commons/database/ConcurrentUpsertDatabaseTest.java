// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.DisabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.EnabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.Overlap;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** Two {@link SqlMerge} writes of one new key at once: the database keeps one row, and the second call waits for the first and answers by how the first one ended. */
@DatabaseTest
@VeridgerKind("INT")
class ConcurrentUpsertDatabaseTest {
    private static final String H2_DUPLICATE_KEY = "H2 retries a duplicate of an uncommitted key of a unique index without waiting on its transaction, so the wait cannot be observed";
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
        return merge("same", content).upsert(template(), UnaryOperator.identity());
    }

    private boolean insertIfAbsent(SqlMerge merge) {
        return merge.insertIfAbsent(template(), UnaryOperator.identity());
    }

    private JdbcTemplate template() {
        JdbcTemplate template = TestSql.template(lease.owner());
        template.setExceptionTranslator(SqlErrors.translator(lease.owner()));
        return template;
    }

    // TODO-CASE a second first write of one key that waits for a transaction that rolls back inserts its own row, by upsert and by insert-if-absent
    @Test
    @DisabledOnDatabase(value = DatabaseProduct.H2, reason = H2_DUPLICATE_KEY)
    void theSecondOfTwoFirstWritesInsertsWhenTheFirstRollsBack() throws Exception {
        Integer upserted = afterRollbackOf(() -> upsert("first"), () -> upsert("second"));
        assertEquals(1, upserted);
        assertEquals(List.of("second"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());

        client().sql("DELETE FROM " + QUALIFIED).update();
        Boolean inserted = afterRollbackOf(() -> insertIfAbsent(merge("same", "first")), () -> insertIfAbsent(merge("same", "third")));
        assertEquals(Boolean.TRUE, inserted);
        assertEquals(List.of("third"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    /** Runs {@code first} in a transaction that stays open until {@code second}, in its own transaction, waits for it, then rolls it back. */
    private <T> T afterRollbackOf(Runnable first, Supplier<T> second) throws Exception {
        DatabaseTransactionManager manager = new DatabaseTransactionManager(lease.owner());
        CompletableFuture<Long> holder = new CompletableFuture<>();
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<?> rolledBack = threads.submit(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
                try {
                    long backend = lease.lockWaits().backendOfThisTransaction(lease.owner());
                    first.run();
                    status.setRollbackOnly();
                    holder.complete(backend);
                    assertTrue(release.await(LIMIT.toSeconds(), TimeUnit.SECONDS));
                } catch (SQLException | InterruptedException failed) {
                    holder.completeExceptionally(failed);
                    throw new IllegalStateException(failed);
                }
            }));
            Future<T> waiter;
            try {
                long backend = holder.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
                waiter = threads.submit(() -> new TransactionTemplate(manager).execute(_ -> second.get()));
                lease.lockWaits().awaitBlockedBy(backend, 1, LIMIT);
            } finally {
                release.countDown();
            }
            rolledBack.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
            return waiter.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        }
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

    @Test
    @VeridgerCase("CF-TC-INT-0014")
    @DisabledOnDatabase(value = DatabaseProduct.H2, reason = H2_DUPLICATE_KEY)
    void theSecondOfTwoFirstUpsertsUpdatesTheRowOfTheFirst() throws Exception {
        Overlap<Integer, Integer> outcome = overlap(() -> upsert("first"), () -> upsert("second"));

        assertNull(outcome.failure());
        assertEquals(1, outcome.first());
        assertEquals(1, outcome.second());
        assertEquals(List.of("second"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0015")
    @DisabledOnDatabase(value = DatabaseProduct.H2, reason = H2_DUPLICATE_KEY)
    void theSecondOfTwoInsertsIfAbsentLeavesTheRowOfTheFirst() throws Exception {
        Overlap<Boolean, Boolean> outcome = overlap(() -> insertIfAbsent(merge("same", "first")), () -> insertIfAbsent(merge("same", "second")));

        assertNull(outcome.failure());
        assertTrue(outcome.first());
        assertEquals(Boolean.FALSE, outcome.second());
        assertEquals(List.of("first"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0016")
    void aConflictOnAnotherUniqueKeyIsThrownAsItIs() throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            TestTables.execute(connection, "CREATE UNIQUE INDEX " + TABLE + "_content ON " + QUALIFIED + " (content)");
        }
        TransactionTemplate transaction = new TransactionTemplate(new DatabaseTransactionManager(lease.owner()));
        transaction.executeWithoutResult(_ -> merge("a", "taken").upsert(template(), UnaryOperator.identity()));

        for (boolean upsert : new boolean[] {true, false}) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> transaction.executeWithoutResult(_ -> {
                if (upsert) {
                    merge("b", "taken").upsert(template(), UnaryOperator.identity());
                } else {
                    insertIfAbsent(merge("b", "taken"));
                }
            }));
            assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, refused.code());
        }
        assertEquals(List.of("a"), client().sql("SELECT name FROM " + QUALIFIED).query(String.class).list());
    }

    // TODO-CASE MariaDB의 innodb_snapshot_isolation에서 스냅샷 뒤에 바뀐 행을 쓰는 병합 쓰기는 경쟁으로 실패
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.MARIADB, reason = "only MariaDB has innodb_snapshot_isolation")
    void anUpsertOfARowChangedSinceTheSnapshotIsAConflict() {
        upsertInItsOwnTransaction("first");
        TransactionTemplate transaction = new TransactionTemplate(new DatabaseTransactionManager(lease.owner()));
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);

        DatabaseException refused = assertThrows(DatabaseException.class, () -> transaction.executeWithoutResult(_ -> {
            //language=MariaDB
            String isolation = "SET SESSION innodb_snapshot_isolation = ON";
            client().sql(isolation).update();
            client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list();
            upsertOnAnotherThread();
            upsert("third");
        }));

        assertEquals(DatabaseFailure.STORE_CONFLICT, refused.code());
        assertEquals(List.of("second"), client().sql("SELECT content FROM " + QUALIFIED).query(String.class).list());
    }

    private void upsertInItsOwnTransaction(String content) {
        new TransactionTemplate(new DatabaseTransactionManager(lease.owner())).executeWithoutResult(_ -> upsert(content));
    }

    /** A thread of its own has no transaction yet, so its write commits while this one stays open. */
    private void upsertOnAnotherThread() {
        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            thread.submit(() -> upsertInItsOwnTransaction("second")).get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        } catch (InterruptedException | ExecutionException | TimeoutException failed) {
            throw new IllegalStateException(failed);
        }
    }
}
