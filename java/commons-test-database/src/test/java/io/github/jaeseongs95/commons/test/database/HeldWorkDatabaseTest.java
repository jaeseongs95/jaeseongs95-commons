// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;

/** A call of a service held in its transaction, and the calls made meanwhile. */
@DatabaseTest
@VeridgerKind("INT")
class HeldWorkDatabaseTest {
    private static final String TABLE = LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE;
    private static final String WRITE = "UPDATE " + TABLE + " SET amount = amount + 1 WHERE id = 1";
    private static final String READ = "SELECT amount FROM " + TABLE + " WHERE id = 1";
    private static final String LOCK = "SELECT amount FROM " + TABLE + " WHERE id = 1 FOR UPDATE";
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(60);
    /** For the call that is made never to end. */
    private static final Duration SHORT = Duration.ofSeconds(5);

    private DatabaseLease lease;
    private DataSource owner;
    private DatabaseTransactionManager manager;

    @BeforeEach
    void oneRow(DatabaseLease database) {
        lease = database;
        owner = database.owner();
        manager = new DatabaseTransactionManager(owner);
        TestSql.client(owner).sql("INSERT INTO " + TABLE + " (id, amount) VALUES (1, 0)").update();
    }

    private <T> HeldWork<T> holding(Callable<T> work) throws Exception {
        return HeldWork.holding(manager, owner, lease.lockWaits(), LIMIT, work);
    }

    /** A write of the row in a transaction of its own. */
    private int write() {
        return new TransactionTemplate(manager).execute(_ -> TestSql.client(owner).sql(WRITE).update());
    }

    private int amount() {
        return TestSql.client(owner).sql(READ).query(Integer.class).single();
    }

    // TODO-CASE 잡은 작업이 실패하면 holding이 그 실패를 그대로 던지고 쓴 것은 남지 않음
    @Test
    void theFailureOfTheHeldCallIsThrownAndNothingStays() {
        Exception reason = new Exception("the reason");

        Exception thrown = assertThrows(Exception.class, () -> holding(() -> {
            TestSql.client(owner).sql(WRITE).update();
            throw reason;
        }).close());

        assertSame(reason, thrown);
        assertEquals(1, write());
        assertEquals(1, amount());
    }

    // TODO-CASE 커밋 뒤에만 쓴 행이 보이고 close만 하면 남지 않음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "a reader here does not wait for a writer")
    void whatTheHeldCallWroteIsSeenAfterTheCommitAlone() throws Exception {
        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            assertEquals(1, held.value());
            assertEquals(0, amount());
        }
        assertEquals(0, amount());

        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            held.commit();
            assertEquals(1, amount());
            assertThrows(IllegalStateException.class, held::rollBack);
        }
    }

    // TODO-CASE commitBefore는 둘째가 막힌 것을 본 뒤 커밋하고, 기다리지 않은 둘째는 답과 함께 실패
    @Test
    void commitBeforeCommitsOnceTheSecondCallWaits() throws Exception {
        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            Integer second = held.commitBefore(this::write);
            assertEquals(1, second);
        }
        assertEquals(2, amount());

        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            AssertionError failure = assertThrows(AssertionError.class, () -> held.commitBefore(() -> 42));
            assertTrue(failure.getMessage().contains("without waiting") && failure.getMessage().contains("42"), failure.getMessage());
        }
        assertEquals(2, amount(), "a held transaction that was not committed is rolled back by close");
    }

    // TODO-CASE commitAgainst는 기다리지 않은 둘째의 답과 실패를 담고 커밋
    @Test
    void commitAgainstCollectsWhatACallThatDoesNotWaitEndedWith() throws Exception {
        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            Overlap<Integer, Integer> both = held.commitAgainst(() -> 42);
            assertEquals(1, both.first());
            assertEquals(42, both.answered());
        }
        IllegalStateException refused = new IllegalStateException("refused");
        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            Overlap<Integer, Integer> both = held.commitAgainst(() -> {
                throw refused;
            });
            assertSame(refused, both.failure());
            assertNull(both.second());
        }
        assertEquals(2, amount());
    }

    // TODO-CASE commitBeforeBoth는 첫째, 둘째 차례로 줄을 세움
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "the second of two waiters for a row queues behind the first")
    void twoCallsQueueBehindALockedRow() throws Exception {
        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(LOCK).query(Integer.class).single())) {
            Overlap<Integer, Integer> both = held.commitBeforeBoth(() -> new TransactionTemplate(manager).execute(_ -> {
                TestSql.client(owner).sql(WRITE).update();
                return amount();
            }), () -> new TransactionTemplate(manager).execute(_ -> {
                TestSql.client(owner).sql(WRITE).update();
                return amount();
            }));

            assertEquals(1, both.first());
            assertEquals(2, both.answered());
        }
    }

    // TODO-CASE 행을 쓴 잡기 뒤에는 줄을 세우지 않고 롤백하며 어느 호출도 시작하지 않음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL counts what a transaction wrote")
    void nothingIsQueuedBehindAWriter() throws Exception {
        AtomicInteger started = new AtomicInteger();
        try (HeldWork<Integer> held = holding(() -> TestSql.client(owner).sql(WRITE).update())) {
            IllegalStateException refused = assertThrows(IllegalStateException.class, () -> held.commitBeforeBoth(started::incrementAndGet, started::incrementAndGet));
            assertTrue(refused.getMessage().contains("wrote a row"), refused.getMessage());
        }
        assertEquals(0, started.get());
        assertEquals(0, amount());
    }

    // TODO-CASE 데이터베이스를 기다리지도 끝나지도 않는 둘째 호출은 한도 뒤에 실패하고 그 스레드는 남지 않음
    @Test
    void aCallThatNeverEndsFailsAfterTheLimitAndLeavesNoThread() throws Exception {
        AtomicInteger interrupted = new AtomicInteger();
        try (HeldWork<Integer> held = HeldWork.holding(manager, owner, lease.lockWaits(), SHORT, () -> TestSql.client(owner).sql(WRITE).update())) {
            AssertionError failure = assertThrows(AssertionError.class, () -> held.commitAgainst(() -> {
                try {
                    Thread.sleep(Duration.ofHours(1));
                } catch (InterruptedException stopped) {
                    interrupted.incrementAndGet();
                    throw stopped;
                }
                return 0;
            }));
            assertTrue(failure.getMessage().contains("did not show"), failure.getMessage());
        }
        assertEquals(1, interrupted.get(), "the close has waited for the thread to end");
    }

    // TODO-CASE 호출자의 연결 위에 잡은 트랜잭션은 닫아도 연결을 닫지 않고 auto-commit을 되돌림
    @Test
    void aHeldTransactionOnTheCallersConnectionLeavesItOpen() throws SQLException {
        try (Connection connection = TestSql.connect(owner)) {
            connection.setAutoCommit(true);
            try (HeldTransaction held = HeldTransaction.on(connection)) {
                assertFalse(connection.getAutoCommit());
                held.sql(WRITE).update();
            }

            assertFalse(connection.isClosed());
            assertTrue(connection.getAutoCommit());
            try (Statement statement = connection.createStatement()) {
                assertEquals(1, statement.executeUpdate(WRITE));
            }
        }
        assertEquals(1, amount());
    }
}
