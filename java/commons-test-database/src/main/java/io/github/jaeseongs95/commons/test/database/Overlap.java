// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
        CountDownLatch firstEnded = new CountDownLatch(1);
        CountDownLatch mayCommit = new CountDownLatch(1);
        AtomicBoolean holds = new AtomicBoolean();
        AtomicLong backend = new AtomicLong();
        ExecutorService pool = threads();
        try {
            Future<A> firstRun = pool.submit(() -> new TransactionTemplate(manager).execute(_ -> {
                try {
                    backend.set(locks.backendOfThisTransaction(dataSource));
                } catch (SQLException failed) {
                    firstEnded.countDown();
                    throw new IllegalStateException("the first call's session could not be named", failed);
                }
                // Twice the limit: the call that waits for the second one must not give up before the wait for it does.
                return runFirst(first, holds, firstEnded, mayCommit, limit.multipliedBy(2));
            }));
            Future<B> secondRun;
            try {
                await(firstEnded, limit);
                if (!holds.get()) {
                    get(firstRun, limit); // it failed: this throws what it ended with
                }
                secondRun = pool.submit(second);
                if (locks.waiters(backend.get(), 1, limit, secondRun::isDone) == null) {
                    if (!maybeBlocking) {
                        throw endedWithoutWaiting("second", secondRun, limit);
                    }
                } else {
                    assertFalse(secondRun.isDone(), "the second call waits for the first one's commit");
                }
            } finally {
                mayCommit.countDown();
            }
            return ended(get(firstRun, limit), secondRun, limit);
        } finally {
            end(pool, limit);
        }
    }

    static <A> A runFirst(Callable<A> first, AtomicBoolean holds, CountDownLatch firstEnded, CountDownLatch mayCommit, Duration limit) {
        try {
            A answer = first.call();
            holds.set(true);
            firstEnded.countDown();
            await(mayCommit, limit);
            return answer;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("the first call was interrupted", interrupted);
        } catch (Exception failed) {
            throw new IllegalStateException("the first call failed", failed);
        } finally {
            firstEnded.countDown();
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
     */
    public static <A, B> Overlap<A, B> queuedFor(LockWaits locks, DataSource dataSource, @Untainted String lock, Duration limit, Callable<A> first, Callable<B> second)
            throws Exception {
        ExecutorService pool = threads();
        try (Connection gate = dataSource.getConnection()) {
            Future<A> firstRun;
            Future<B> secondRun;
            gate.setAutoCommit(false);
            Throwable primary = null;
            try (Statement statement = gate.createStatement()) {
                statement.execute(lock);
                long gateBackend = locks.backendOf(gate);
                firstRun = pool.submit(first);
                var waiting = locks.waiters(gateBackend, 1, limit, firstRun::isDone);
                if (waiting == null) {
                    throw endedWithoutWaiting("first", firstRun, limit);
                }
                assertTrue(waiting.size() == 1, () -> "one waiter was expected behind the gate, the database lists " + waiting);
                secondRun = pool.submit(second);
                Future<A> holder = firstRun;
                Future<B> behind = secondRun;
                if (locks.waiters(waiting.getFirst(), 1, limit, () -> holder.isDone() || behind.isDone()) == null) {
                    throw holder.isDone() ? endedWithoutWaiting("first", holder, limit) : endedWithoutWaiting("second", behind, limit);
                }
            } catch (Throwable failure) {
                primary = failure;
                throw failure;
            } finally {
                releaseGate(gate, primary);
            }
            return ended(get(firstRun, limit), secondRun, limit);
        } finally {
            end(pool, limit);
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

    private static AssertionError endedWithoutWaiting(String which, Future<?> run, Duration limit) throws Exception {
        try {
            Object answer = get(run, limit);
            return new AssertionError("the " + which + " call ended without waiting; it answered " + answer);
        } catch (ExecutionException failed) {
            return new AssertionError("the " + which + " call failed without waiting: " + failed.getCause(), failed.getCause());
        }
    }

    private static <A, B> Overlap<A, B> ended(A answer, Future<B> secondRun, Duration limit) throws Exception {
        try {
            return new Overlap<>(answer, get(secondRun, limit), null);
        } catch (ExecutionException failed) {
            return new Overlap<>(answer, null, failed.getCause());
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

    private static ExecutorService threads() {
        // Platform threads, as in the shared parallel runner: a blocked JDBC call pins a virtual thread's carrier.
        return Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().name("overlap-", 0).factory());
    }

    /** Interrupts what still runs and waits no longer than the limit: ExecutorService.close() would wait without an end. */
    private static void end(ExecutorService pool, Duration limit) {
        pool.shutdownNow();
        try {
            // Threads that do not end in time are daemons, the test has failed already and the lease closes their connections.
            pool.awaitTermination(limit.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static <T> T get(Future<T> run, Duration limit) throws Exception {
        try {
            return run.get(limit.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException stuck) {
            throw new AssertionError("a call did not end within " + limit, stuck);
        }
    }

    private static void await(CountDownLatch latch, Duration limit) throws InterruptedException {
        assertTrue(latch.await(limit.toNanos(), TimeUnit.NANOSECONDS), "the other call did not come this far");
    }
}
