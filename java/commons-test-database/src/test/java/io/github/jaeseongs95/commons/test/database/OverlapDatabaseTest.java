// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;
import io.github.jaeseongs95.commons.test.Parallel;

/** The waits that {@link Overlap}, {@link LockWaits} and {@link HeldTransaction} make and end. */
@DatabaseTest
@VeridgerKind("INT")
class OverlapDatabaseTest {
    private static final String TABLE = LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE;
    private static final String WRITE = "UPDATE " + TABLE + " SET amount = amount + 1 WHERE id = 1";
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(60);
    /** For the call that is made never to end. */
    private static final Duration SHORT = Duration.ofSeconds(5);

    private DatabaseLease lease;

    @BeforeEach
    void oneRow(DatabaseLease database) {
        lease = database;
        TestSql.client(database.owner()).sql("INSERT INTO " + TABLE + " (id, amount) VALUES (1, 0)").update();
    }

    private int write(DataSource dataSource) {
        return TestSql.client(dataSource).sql(WRITE).update();
    }

    // TODO-CASE a second call that never ends fails the test after the limit instead of hanging it
    @Test
    void aSecondCallThatNeverEndsFailsAfterTheLimit() {
        DataSource owner = lease.owner();
        DatabaseTransactionManager manager = new DatabaseTransactionManager(owner);

        AssertionError failure = assertThrows(AssertionError.class, () -> Overlap.of(lease.lockWaits(), manager, owner, SHORT, () -> write(owner),
                () -> {
                    new TransactionTemplate(manager).executeWithoutResult(_ -> write(owner));
                    Thread.sleep(Duration.ofHours(1));
                    return 0;
                }));

        assertTrue(failure.getMessage().contains("did not end"), failure.getMessage());
    }

    // TODO-CASE a second call that ends without waiting fails the test at once with what it answered
    @Test
    void aSecondCallThatDoesNotWaitFailsWithItsAnswer() {
        DataSource owner = lease.owner();
        DatabaseTransactionManager manager = new DatabaseTransactionManager(owner);

        AssertionError failure = assertThrows(AssertionError.class, () -> Overlap.of(lease.lockWaits(), manager, owner, LIMIT, () -> write(owner), () -> 42));

        assertTrue(failure.getMessage().contains("without waiting") && failure.getMessage().contains("42"), failure.getMessage());
    }

    // TODO-CASE waiters that hold every connection of their pool are still observed
    @Test
    void waitersThatExhaustTheirPoolAreObserved() throws Exception {
        if (lease.product() != DatabaseProduct.POSTGRESQL) {
            return; // a table lock queues every waiter directly behind its holder; a row lock queues them behind each other
        }
        int waiters = 8;
        try (HikariDataSource pool = lease.newPool(waiters + 1, List.of())) {
            List<Future<Integer>> reads = new ArrayList<>();
            try (HeldTransaction holder = HeldTransaction.on(pool)) {
                holder.sql("LOCK TABLE " + TABLE + " IN ACCESS EXCLUSIVE MODE").update();
                for (int i = 0; i < waiters; i++) {
                    reads.add(Parallel.start(() -> TestSql.client(pool).sql("SELECT amount FROM " + TABLE + " WHERE id = 1").query(Integer.class).single()));
                }

                lease.lockWaits().awaitBlockedBy(holder.backend(), waiters, LIMIT);
                holder.commit();
            }
            for (Future<Integer> read : reads) {
                assertEquals(0, read.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            }
        }
    }

    // TODO-CASE a task started behind a held transaction is waiting when the call returns and ends after the commit
    @Test
    void aTaskStartedBehindAHeldTransactionGoesOnAfterTheCommit() throws Exception {
        try (HeldTransaction holder = HeldTransaction.on(lease.owner())) {
            holder.sql(WRITE).update();

            Future<Integer> behind = holder.startBehind(lease.lockWaits(), LIMIT, () -> write(lease.owner()));

            assertFalse(behind.isDone());
            holder.commit();
            assertEquals(1, behind.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
    }
}
