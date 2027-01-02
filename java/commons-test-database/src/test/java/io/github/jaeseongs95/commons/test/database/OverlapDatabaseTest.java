// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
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

    @Test
    @VeridgerCase("CF-TC-INT-0036")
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

    @Test
    @VeridgerCase("CF-TC-INT-0037")
    void aSecondCallThatDoesNotWaitFailsWithItsAnswer() {
        DataSource owner = lease.owner();
        DatabaseTransactionManager manager = new DatabaseTransactionManager(owner);

        AssertionError failure = assertThrows(AssertionError.class, () -> Overlap.of(lease.lockWaits(), manager, owner, LIMIT, () -> write(owner), () -> 42));

        assertTrue(failure.getMessage().contains("without waiting") && failure.getMessage().contains("42"), failure.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0038")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "a table lock queues every waiter directly behind its holder; a row lock queues them behind each other")
    void waitersThatExhaustTheirPoolAreObserved() throws Exception {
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

    @Test
    @VeridgerCase("CF-TC-INT-0039")
    void aTaskStartedBehindAHeldTransactionGoesOnAfterTheCommit() throws Exception {
        try (HeldTransaction holder = HeldTransaction.on(lease.owner())) {
            holder.sql(WRITE).update();

            Future<Integer> behind = holder.startBehind(lease.lockWaits(), LIMIT, () -> write(lease.owner()));

            assertFalse(behind.isDone());
            holder.commit();
            assertEquals(1, behind.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
    }

    // TODO-CASE the one session that waits behind a holder is named, and it is the one the database lists as blocked
    @Test
    void theSoleWaiterBehindAHolderIsNamed() throws Exception {
        try (HeldTransaction holder = HeldTransaction.on(lease.owner())) {
            holder.sql(WRITE).update();
            assertEquals(List.of(), lease.lockWaits().blockedBy(holder.backend()));

            Future<Integer> behind = Parallel.start(() -> write(lease.owner()));
            long waiter = lease.lockWaits().awaitSoleWaiterBlockedBy(holder.backend(), LIMIT);

            assertEquals(List.of(waiter), lease.lockWaits().blockedBy(holder.backend()));
            holder.commit();
            assertEquals(1, behind.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
    }

    // TODO-CASE startBehind는 부른 쪽 트랜잭션의 잠금을 기다리는 것을 보고 돌아오며 커밋 뒤에 일이 끝남
    @Test
    void aTaskStartedBehindTheTransactionOfTheCallerGoesOnAfterIt() throws Exception {
        DataSource owner = lease.owner();
        List<Future<Integer>> behind = new ArrayList<>();

        new TransactionTemplate(new DatabaseTransactionManager(owner)).executeWithoutResult(_ -> {
            write(owner);
            behind.add(start(owner, () -> write(owner)));
            assertFalse(behind.getFirst().isDone());
        });

        assertEquals(1, behind.getFirst().get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        assertEquals(2, TestSql.client(owner).sql("SELECT amount FROM " + TABLE + " WHERE id = 1").query(Integer.class).single());
    }

    // TODO-CASE startBehind는 기다리지 않고 끝난 일을 그 답과 함께 실패로 알림
    @Test
    void aTaskThatDoesNotWaitForTheCallerFails() {
        DataSource owner = lease.owner();

        new TransactionTemplate(new DatabaseTransactionManager(owner)).executeWithoutResult(_ -> {
            AssertionError failure = assertThrows(AssertionError.class, () -> lease.lockWaits().startBehind(owner, () -> 42, LIMIT));
            assertTrue(failure.getMessage().contains("without waiting") && failure.getMessage().contains("42"), failure.getMessage());
        });
    }

    // TODO-CASE startBehind는 트랜잭션 밖에서 일을 시작하지 않고 실패함
    @Test
    void nothingIsStartedOutsideATransaction() {
        AtomicInteger started = new AtomicInteger();

        assertThrows(IllegalStateException.class, () -> lease.lockWaits().startBehind(lease.owner(), started::incrementAndGet, LIMIT));

        assertEquals(0, started.get());
    }

    private Future<Integer> start(DataSource transactional, Callable<Integer> task) {
        try {
            return lease.lockWaits().startBehind(transactional, task, LIMIT);
        } catch (SQLException | InterruptedException failure) {
            throw new AssertionError(failure);
        }
    }

    // TODO-CASE queuedFor는 행을 쓴 잠금 문을 거절하고 어느 호출도 시작하지 않음
    @Test
    void aLockStatementThatWritesARowIsRefused() {
        AtomicInteger started = new AtomicInteger();

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> Overlap.queuedFor(lease.lockWaits(), lease.owner(), WRITE, LIMIT, started::incrementAndGet, started::incrementAndGet));

        assertTrue(refused.getMessage().contains("wrote a row"), refused.getMessage());
        assertEquals(0, started.get());
        assertEquals(0, TestSql.client(lease.owner()).sql("SELECT amount FROM " + TABLE + " WHERE id = 1").query(Integer.class).single());
    }

    // TODO-CASE 아무것도 잠그지 않는 문으로 queuedFor를 부르면 그 문을 알려 실패
    @Test
    void aStatementThatLocksNothingIsNamed() {
        String read = "SELECT amount FROM " + TABLE;

        AssertionError failure = assertThrows(AssertionError.class, () -> Overlap.queuedFor(lease.lockWaits(), lease.owner(), read, LIMIT, () -> 1, () -> 2));

        assertTrue(failure.getMessage().contains("without waiting") && failure.getMessage().contains(read), failure.getMessage());
    }
}
