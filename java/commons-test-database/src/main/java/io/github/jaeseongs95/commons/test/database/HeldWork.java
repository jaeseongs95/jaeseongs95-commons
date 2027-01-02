// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * A call of a service held in its transaction: the call has run on a thread of its own, and the transaction of a Spring transaction manager stays open, with its locks, until the
 * test commits or rolls it back. Calls made meanwhile meet those locks, so the order of the two sides is decided by the database and not by chance. Closing rolls back a
 * transaction the test did not end. Nothing is tried again.
 *
 * <p>For a transaction of statements the test writes itself, see {@link HeldTransaction}.
 *
 * @param <T> what the held call answers
 */
public final class HeldWork<T> implements AutoCloseable {
    /** The rows the transaction of the session has inserted, updated and deleted, as PostgreSQL counts them; a row lock counts as none. */
    static final String ROWS_WRITTEN = "SELECT COALESCE(SUM(n_tup_ins + n_tup_upd + n_tup_del), 0) FROM pg_stat_xact_user_tables";

    private final LockWaits locks;
    private final Duration limit;
    private final Calls calls;
    private final CountDownLatch held = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private @Nullable Future<?> transaction;
    private volatile @Nullable Answered<T> answered;
    private volatile long backend;
    private volatile long written;
    private volatile boolean rollBack;
    private volatile boolean holds;
    private boolean ended;

    private HeldWork(LockWaits locks, Duration limit) {
        this.locks = locks;
        this.limit = limit;
        this.calls = new Calls(limit);
    }

    /** What the held call answered, once it has: the wrapper tells an answer apart from no answer yet. */
    private record Answered<T>(T value) {
    }

    /** What the held call failed with, on its way through the transaction template, which rolls back for it. */
    static final class Failed extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;

        Failed(Exception cause) {
            super(cause);
        }
    }

    /** Runs a call where only unchecked exceptions pass; an interrupt stays on the thread. */
    static <T> T run(Callable<T> work) {
        try {
            return work.call();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Failed(interrupted);
        } catch (Exception failed) {
            throw new Failed(failed);
        }
    }

    /**
     * Runs {@code work} in a new transaction of {@code manager} and returns with that transaction still open.
     *
     * @param <T> what the call answers
     * @param manager the transaction manager of the held transaction
     * @param dataSource the data source of {@code manager}
     * @param locks observer of the database of the calls
     * @param limit the longest each wait may take
     * @param work the call that is held
     * @return the open transaction
     * @throws Exception what {@code work} threw; the transaction is then rolled back
     */
    public static <T> HeldWork<T> holding(PlatformTransactionManager manager, DataSource dataSource, LockWaits locks, Duration limit, Callable<T> work) throws Exception {
        Objects.requireNonNull(manager, "manager");
        Objects.requireNonNull(dataSource, "dataSource");
        Objects.requireNonNull(work, "work");
        HeldWork<T> made = new HeldWork<>(locks, limit);
        boolean holds = false;
        try {
            made.begin(manager, dataSource, work);
            holds = true;
            return made;
        } finally {
            if (!holds) {
                made.close();
            }
        }
    }

    private void begin(PlatformTransactionManager manager, DataSource dataSource, Callable<T> work) throws Exception {
        Future<?> started = calls.start(() -> {
            try {
                new TransactionTemplate(manager).executeWithoutResult(status -> {
                    try {
                        backend = locks.backendOfThisTransaction(dataSource);
                        answered = new Answered<>(run(work));
                        written = rowsWritten(dataSource);
                        holds = true;
                        held.countDown();
                        release.await();
                        if (rollBack) {
                            status.setRollbackOnly();
                        }
                    } catch (SQLException failed) {
                        throw new Failed(failed);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new Failed(interrupted);
                    }
                });
            } finally {
                held.countDown();
            }
            return 0;
        });
        transaction = started;
        assertTrue(held.await(limit.toNanos(), TimeUnit.NANOSECONDS), () -> "the held call did not end within " + limit);
        // The latch also opens when the call fails; the transaction has then been rolled back or is about to be.
        if (!holds) {
            ended = true;
            end(started);
        }
    }

    /** Only PostgreSQL counts what a transaction wrote; elsewhere the answer is 0. */
    private static long rowsWritten(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String product = jdbc.execute((ConnectionCallback<String>) connection -> connection.getMetaData().getDatabaseProductName());
        if (DatabaseProduct.ofProductName(Objects.requireNonNull(product, "product")) != DatabaseProduct.POSTGRESQL) {
            return 0;
        }
        return Objects.requireNonNull(jdbc.queryForObject(ROWS_WRITTEN, Long.class), "rows written");
    }

    /** Waits for the transaction to end and throws what it ended with. */
    private void end(Future<?> started) throws Exception {
        try {
            calls.answer(started);
        } catch (ExecutionException failed) {
            throw thrown(failed);
        }
    }

    /** The exception a call ended with, to be thrown as it was; an {@code Error} is thrown here. */
    private static Exception thrown(ExecutionException failed) {
        Throwable cause = failed.getCause();
        if (cause instanceof Failed wrapped) {
            cause = wrapped.getCause();
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return cause instanceof Exception exception ? exception : failed;
    }

    /**
     * What the held call answered.
     *
     * @return the answer, which may be {@code null}
     */
    public @Nullable T value() {
        Answered<T> current = answered;
        return current == null ? null : current.value();
    }

    /**
     * The session id of the held transaction.
     *
     * @return the id, as the views of waiting locks name it
     */
    public long backend() {
        return backend;
    }

    /**
     * Commits the held transaction and waits for its end.
     *
     * @return what the held call answered
     * @throws Exception if the commit fails
     * @throws IllegalStateException if the transaction has ended
     */
    public @Nullable T commit() throws Exception {
        finish(false);
        return value();
    }

    /**
     * Rolls the held transaction back and waits for its end.
     *
     * @throws Exception if the rollback fails
     * @throws IllegalStateException if the transaction has ended
     */
    public void rollBack() throws Exception {
        finish(true);
    }

    private void finish(boolean undo) throws Exception {
        requireOpen();
        ended = true;
        rollBack = undo;
        release.countDown();
        end(Objects.requireNonNull(transaction, "transaction"));
    }

    private void requireOpen() {
        if (ended) {
            throw new IllegalStateException("the held transaction has ended");
        }
    }

    /**
     * Starts {@code second}, waits until the database shows it waiting for the held transaction, commits and answers what it answered. A call that ends without having waited
     * was not held off by the transaction and fails the test.
     *
     * @param <B> what the second call answers
     * @param second the call made while the transaction is open
     * @return the answer of the second call
     * @throws Exception what {@code second} threw after the commit, or what the commit or the observation threw
     * @throws AssertionError if {@code second} ends without waiting, or a wait passes the limit
     */
    public <B> @Nullable B commitBefore(Callable<B> second) throws Exception {
        Overlap<T, B> both = overlap(second, true);
        Throwable failure = both.failure();
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof Exception exception) {
            throw exception;
        }
        return both.second();
    }

    /**
     * Starts {@code second}, commits when it waits for the held transaction or has ended, and answers both outcomes: for a race whose assertions judge a second call that did not
     * wait.
     *
     * @param <B> what the second call answers
     * @param second the call made while the transaction is open
     * @return the answer of the held call, and the answer or the failure of the second
     * @throws Exception if the commit or the observation fails
     */
    public <B> Overlap<T, B> commitAgainst(Callable<B> second) throws Exception {
        return overlap(second, false);
    }

    <B> Overlap<T, B> overlap(Callable<B> second, boolean mustWait) throws Exception {
        requireOpen();
        Future<B> run = calls.start(second);
        if (locks.waiters(backend, 1, limit, run::isDone) == null) {
            if (mustWait) {
                throw endedWithoutWaiting("second", run);
            }
        } else {
            assertFalse(run.isDone(), "the second call waits for the held transaction's end");
        }
        commit();
        return outcome(calls, Objects.requireNonNull(answered, "answered").value(), run);
    }

    /**
     * Queues two calls behind the held transaction, the second behind the first, then commits. The order holds only because the held transaction locks a row without writing it
     * ({@code SELECT ... FOR UPDATE}): a written row leaves a new version, for which both calls would race. So a held transaction that wrote a row is rolled back and refused, on
     * PostgreSQL, the one product that counts what a transaction wrote.
     *
     * @param <A> what the first call answers
     * @param <B> what the second call answers
     * @param first the call that goes first
     * @param second the call queued behind {@code first}
     * @return the answer of the first call, and the answer or the failure of the second
     * @throws Exception what {@code first} threw, or what the commit or the observation threw
     * @throws IllegalStateException if the held transaction wrote a row
     * @throws AssertionError if a call ends without waiting, or a wait passes the limit
     */
    public <A, B> Overlap<A, B> commitBeforeBoth(Callable<A> first, Callable<B> second) throws Exception {
        requireOpen();
        if (written > 0) {
            rollBack();
            throw new IllegalStateException("the transaction that two calls queue behind wrote a row; lock it with SELECT ... FOR UPDATE, or either of the two could go first");
        }
        Future<A> one = calls.start(first);
        List<Long> waiting = locks.waiters(backend, 1, limit, one::isDone);
        if (waiting == null) {
            throw endedWithoutWaiting("first", one);
        }
        assertEquals(1, waiting.size(), () -> "one waiter was expected behind the held transaction, the database lists " + waiting);
        Future<B> two = calls.start(second);
        if (locks.waiters(waiting.getFirst(), 1, limit, () -> one.isDone() || two.isDone()) == null) {
            throw one.isDone() ? endedWithoutWaiting("first", one) : endedWithoutWaiting("second", two);
        }
        commit();
        try {
            return outcome(calls, calls.answer(one), two);
        } catch (ExecutionException failed) {
            throw thrown(failed);
        }
    }

    private AssertionError endedWithoutWaiting(String which, Future<?> run) throws InterruptedException {
        return Overlap.endedWithoutWaiting(calls, which, run, "");
    }

    /** The outcome of two calls of which the first has answered. */
    static <A, B> Overlap<A, B> outcome(Calls calls, A answer, Future<B> second) throws InterruptedException {
        try {
            return new Overlap<>(answer, calls.answer(second), null);
        } catch (ExecutionException failed) {
            return new Overlap<>(answer, null, failed.getCause());
        }
    }

    /**
     * Rolls back a transaction the test did not end, and ends the threads of the calls.
     *
     * @throws IllegalStateException if the rollback fails
     */
    @Override
    public void close() {
        try (calls) {
            Future<?> started = transaction;
            if (!ended && started != null) {
                ended = true;
                rollBack = true;
                release.countDown();
                // A held call that still runs is interrupted by the closing of the calls.
                if (holds) {
                    calls.answer(started);
                }
            }
        } catch (ExecutionException failed) {
            throw new IllegalStateException("the held transaction could not be rolled back", failed.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
