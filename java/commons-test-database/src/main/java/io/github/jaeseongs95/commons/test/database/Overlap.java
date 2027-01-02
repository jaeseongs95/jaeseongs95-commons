// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.PlatformTransactionManager;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * Two calls of a service on two connections, made to overlap by the database and not by chance: the first call has done its work in a transaction the test holds open when the second
 * one comes in; the test waits until the database says the second is blocked by the first ({@link LockWaits}); then the first commits and the second goes on. What each of them ended
 * with is the result: {@code first} is what the first call answered, and the second has either an answer or a failure. Nothing is tried again.
 *
 * <p>A service that opens its own transaction and refuses one that is open cannot be held that way. Its two calls are made to queue for a row both of them lock
 * ({@link #queuedFor}).
 *
 * <p>Every wait ends after the limit the caller gives, and a call that ends without having waited fails the test at once with what it ended with.
 *
 * @param <A> return type of the first call
 * @param <B> return type of the second call
 * @param first result returned by the first call
 * @param second result returned by the second call, or {@code null} if it failed or returned {@code null}
 * @param failure exception thrown by the second call, or {@code null} if it succeeded
 */
public record Overlap<A, B>(A first, @Nullable B second, @Nullable Throwable failure) {
    /**
     * Runs {@code first} inside an open transaction, waits until {@code second} is blocked by it on a database lock, then commits {@code first} and collects both outcomes.
     *
     * @param <A> return type of {@code first}
     * @param <B> return type of {@code second}
     * @param locks observer of the database of the calls
     * @param manager transaction manager for {@code first}
     * @param dataSource data source backing {@code manager}
     * @param limit the longest each wait may take
     * @param first call executed inside the held transaction
     * @param second call started while {@code first}'s transaction is open
     * @return the outcomes of both calls
     * @throws Exception if execution or lock observation fails
     * @throws AssertionError if {@code second} ends without waiting, or a wait passes the limit
     */
    public static <A, B> Overlap<A, B> of(LockWaits locks, PlatformTransactionManager manager, DataSource dataSource, Duration limit, Callable<A> first, Callable<B> second)
            throws Exception {
        return held(locks, manager, dataSource, limit, first, second, false);
    }

    /**
     * As {@link #of}, for a race whose assertions judge a second call that did not wait: the first commits when the second is blocked by it or has ended.
     *
     * @param <A> return type of {@code first}
     * @param <B> return type of {@code second}
     * @param locks observer of the database of the calls
     * @param manager transaction manager for {@code first}
     * @param dataSource data source backing {@code manager}
     * @param limit the longest each wait may take
     * @param first call executed inside the held transaction
     * @param second call started while {@code first}'s transaction is open
     * @return the outcomes of both calls
     * @throws Exception if execution or lock observation fails
     */
    public static <A, B> Overlap<A, B> ofMaybeBlocking(LockWaits locks, PlatformTransactionManager manager, DataSource dataSource, Duration limit, Callable<A> first,
            Callable<B> second) throws Exception {
        return held(locks, manager, dataSource, limit, first, second, true);
    }

    private static <A, B> Overlap<A, B> held(LockWaits locks, PlatformTransactionManager manager, DataSource dataSource, Duration limit, Callable<A> first, Callable<B> second,
            boolean maybeBlocking) throws Exception {
        try (HeldWork<A> work = HeldWork.holding(manager, dataSource, locks, limit, first)) {
            return work.overlap(second, !maybeBlocking);
        }
    }

    /**
     * Two calls that each open their own transaction, both under way before either has written the row that {@code lock} (a {@code SELECT ... FOR UPDATE}) names: the test holds the
     * row until the first call waits for it and the second waits behind the first, then lets it go without a change. The first call goes on first. The order holds only because the
     * gate locks the row without writing it: a written row leaves a new version, for which both calls would race.
     *
     * @param <A> return type of {@code first}
     * @param <B> return type of {@code second}
     * @param locks observer of the database of the calls
     * @param dataSource data source for the gate connection
     * @param lock SQL lock query held by the gate connection
     * @param limit the longest each wait may take
     * @param first first call queued behind the gate
     * @param second second call queued behind {@code first}
     * @return the outcomes of both calls
     * @throws Exception if execution, locking, or rollback fails
     * @throws AssertionError if a call ends without waiting, or a wait passes the limit
     * @throws IllegalStateException if the lock statement wrote a row
     */
    public static <A, B> Overlap<A, B> queuedFor(LockWaits locks, DataSource dataSource, @Untainted String lock, Duration limit, Callable<A> first, Callable<B> second)
            throws Exception {
        String hint = "; does the lock statement lock a row that both calls write? It was: " + lock;
        try (Calls calls = new Calls(limit); Connection gate = dataSource.getConnection()) {
            Future<A> firstRun;
            Future<B> secondRun;
            gate.setAutoCommit(false);
            Throwable primary = null;
            try (Statement statement = gate.createStatement()) {
                statement.execute(lock);
                requireNoRowWritten(gate, statement, lock);
                long gateBackend = locks.backendOf(gate);
                firstRun = calls.start(first);
                var waiting = locks.waiters(gateBackend, 1, limit, firstRun::isDone);
                if (waiting == null) {
                    throw endedWithoutWaiting(calls, "first", firstRun, hint);
                }
                assertEquals(1, waiting.size(), () -> "one waiter was expected behind the gate, the database lists " + waiting);
                secondRun = calls.start(second);
                Future<A> holder = firstRun;
                Future<B> behind = secondRun;
                if (locks.waiters(waiting.getFirst(), 1, limit, () -> holder.isDone() || behind.isDone()) == null) {
                    throw holder.isDone() ? endedWithoutWaiting(calls, "first", holder, hint) : endedWithoutWaiting(calls, "second", behind, hint);
                }
            } catch (Throwable failure) {
                primary = failure;
                throw failure;
            } finally {
                releaseGate(gate, primary);
            }
            return HeldWork.outcome(calls, calls.answer(firstRun), secondRun);
        }
    }

    /**
     * A lock statement that writes a row leaves a new version of it, for which the two calls would race: it is refused. Every product counts the rows an update statement
     * changed ({@code LOCK TABLE} counts none); PostgreSQL also counts what a query wrote.
     */
    private static void requireNoRowWritten(Connection gate, Statement statement, String lock) throws SQLException {
        long written = statement.getUpdateCount();
        if (written <= 0 && DatabaseProduct.ofProductName(gate.getMetaData().getDatabaseProductName()) == DatabaseProduct.POSTGRESQL) {
            try (Statement count = gate.createStatement(); ResultSet rows = count.executeQuery(HeldWork.ROWS_WRITTEN)) {
                SessionLock.requireRow(rows);
                written = rows.getLong(1);
            }
        }
        if (written > 0) {
            throw new IllegalStateException("the lock statement wrote a row, so either of the two calls could go first; lock it with SELECT ... FOR UPDATE: " + lock);
        }
    }

    static void releaseGate(Connection gate, @Nullable Throwable primary) throws Exception {
        Throwable cleanupFailure = null;
        try {
            gate.rollback();
        } catch (Throwable rollbackFailure) {
            if (primary != null) {
                primary.addSuppressed(rollbackFailure);
            } else {
                cleanupFailure = rollbackFailure;
            }
        }
        try {
            gate.setAutoCommit(true);
        } catch (Throwable autoCommitFailure) {
            if (primary != null) {
                primary.addSuppressed(autoCommitFailure);
            } else if (cleanupFailure == null) {
                cleanupFailure = autoCommitFailure;
            } else {
                cleanupFailure.addSuppressed(autoCommitFailure);
            }
        }
        if (primary == null && cleanupFailure != null) {
            if (cleanupFailure instanceof Exception exception) {
                throw exception;
            }
            throw (Error) cleanupFailure;
        }
    }

    static AssertionError endedWithoutWaiting(Calls calls, String which, Future<?> run, String hint) throws InterruptedException {
        try {
            Object answer = calls.answer(run);
            return new AssertionError("the " + which + " call ended without waiting; it answered " + answer + hint);
        } catch (ExecutionException failed) {
            return new AssertionError("the " + which + " call failed without waiting: " + failed.getCause() + hint, failed.getCause());
        }
    }

    /**
     * What the second call answered, which must not have failed.
     *
     * @return the return value of the second call, or {@code null} if it returned {@code null}
     */
    public @Nullable B answered() {
        assertNull(failure, () -> "the second call failed: " + failure);
        return second;
    }
}
