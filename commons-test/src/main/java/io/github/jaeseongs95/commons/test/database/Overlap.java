// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
 * <p>A service that opens its own transaction and refuses one that is open cannot be held that way. Its two calls are made to queue for a row both of them write ({@link #queuedFor}).
 */
public record Overlap<A, B>(A first, @Nullable B second, @Nullable Throwable failure) {
    private static final Duration LIMIT = Duration.ofSeconds(120);

    public static <A, B> Overlap<A, B> of(PlatformTransactionManager manager, DataSource dataSource, Callable<A> first, Callable<B> second) throws Exception {
        CountDownLatch firstEnded = new CountDownLatch(1);
        CountDownLatch mayCommit = new CountDownLatch(1);
        AtomicBoolean holds = new AtomicBoolean();
        AtomicLong backend = new AtomicLong();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<A> firstRun = pool.submit(() -> new TransactionTemplate(manager).execute(_ -> {
                backend.set(LockWaits.backendOfThisTransaction(dataSource));
                try {
                    A answer = first.call();
                    holds.set(true);
                    firstEnded.countDown();
                    await(mayCommit);
                    return answer;
                } catch (Exception failed) {
                    throw new IllegalStateException("the first call failed", failed);
                } finally {
                    firstEnded.countDown();
                }
            }));
            Future<B> secondRun;
            try {
                await(firstEnded);
                if (!holds.get()) {
                    get(firstRun); // it failed: this throws what it ended with
                }
                secondRun = pool.submit(second);
                LockWaits.awaitWaiterBlockedBy(backend.get(), LIMIT, "the second call did not come to wait for the first");
                assertFalse(secondRun.isDone(), "the second call waits for the first one's commit");
            } finally {
                mayCommit.countDown();
            }
            return ended(get(firstRun), secondRun);
        }
    }

    /**
     * Two calls that each open their own transaction, both under way before either has written the row that {@code lock} (a {@code SELECT ... FOR UPDATE}) names: the test holds the row until
     * the first call waits for it and the second waits behind the first, then lets it go without a change. The first call goes on first.
     */
    public static <A, B> Overlap<A, B> queuedFor(DataSource dataSource, @Untainted String lock, Callable<A> first, Callable<B> second) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2); Connection gate = dataSource.getConnection()) {
            Future<A> firstRun;
            Future<B> secondRun;
            gate.setAutoCommit(false);
            try (Statement statement = gate.createStatement()) {
                statement.execute(lock);
                firstRun = pool.submit(first);
                long firstBackend = LockWaits.awaitWaiterBackendBlockedBy(LockWaits.backendOf(gate), LIMIT, "the first call did not come to wait for the row");
                secondRun = pool.submit(second);
                LockWaits.awaitWaiterBlockedBy(firstBackend, LIMIT, "the second call did not come to wait behind the first");
            } finally {
                gate.rollback();
            }
            return ended(get(firstRun), secondRun);
        }
    }

    private static <A, B> Overlap<A, B> ended(A answer, Future<B> secondRun) throws Exception {
        try {
            return new Overlap<>(answer, get(secondRun), null);
        } catch (ExecutionException failed) {
            return new Overlap<>(answer, null, failed.getCause());
        }
    }

    /** What the second call answered, which must not have failed. */
    public @Nullable B answered() {
        assertNull(failure, () -> "the second call failed: " + failure);
        return second;
    }

    private static <T> T get(Future<T> run) throws Exception {
        return run.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(LIMIT.toSeconds(), TimeUnit.SECONDS), "the other call did not come this far");
    }
}
