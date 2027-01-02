// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.Parallel;

/**
 * How a test that makes two transactions overlap sees, from the database, that one of them waits for a lock of the other. The question is always about the holder the test itself
 * made: the session id of the holder's connection ({@link #backendOf}) is taken from that connection, and the wait that counts is one the database says this holder blocks. A wait
 * of some other connection blocks on someone else and is not counted, so it can never make a test pass that has not seen its own wait.
 *
 * <p>The waiter's connection is borrowed by the code under test and its id is not known to the test; that is why the holder is what is named. The observing statements run on a
 * connection of their own, outside every pool, so a pool that the waiters exhaust cannot stop the observation.
 *
 * <p>The catalog that names who blocks whom is the database product's. The loop waits on that condition, not on a clock: the pause between two looks is a short sleep (no spinning: a
 * test machine may have one CPU), and the limit is only ever reached by a failure.
 */
public final class LockWaits {
    private final DataSource observer;
    private @Nullable DatabaseProduct product;

    private LockWaits(DataSource observer) {
        this.observer = observer;
    }

    /**
     * Observes through connections of {@code observer}, which is to be outside the pool of the code under test and connected to the same database.
     *
     * @param observer source of the observing connections
     * @return the observer
     */
    public static LockWaits observing(DataSource observer) {
        return new LockWaits(observer);
    }

    private synchronized DatabaseProduct product() throws SQLException {
        DatabaseProduct current = product;
        if (current == null) {
            try (Connection connection = observer.getConnection()) {
                current = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName());
            }
            product = current;
        }
        return current;
    }

    /**
     * The session id of a connection the test holds itself (the holder of a lock the test took with it).
     *
     * @param connection open JDBC connection held by the test
     * @return database session id of {@code connection}
     * @throws SQLException if querying the session id fails
     */
    public long backendOf(Connection connection) throws SQLException {
        return sessionOf(connection, product());
    }

    static long sessionOf(Connection connection, DatabaseProduct product) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(product.dialect().sessionIdQuery())) {
            assertTrue(rows.next(), "the database gave no session id");
            return rows.getLong(1);
        }
    }

    /**
     * The session id of the connection the transaction of the calling thread runs on: for a holder whose connection is a pool's, taken inside the transaction that holds the lock.
     * Called outside such a transaction it would answer for some other connection, so it fails instead.
     *
     * @param dataSource data source bound to the active transaction manager
     * @return database session id of the active transaction's connection
     * @throws SQLException if the product cannot be asked
     */
    public long backendOfThisTransaction(DataSource dataSource) throws SQLException {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.hasResource(dataSource)) {
            throw new IllegalStateException("the holder's backend is taken inside the transaction that holds the lock, on the data source of its transaction manager");
        }
        Long backend = new JdbcTemplate(dataSource).queryForObject(product().dialect().sessionIdQuery(), Long.class);
        if (backend == null) {
            throw new IllegalStateException("the database gave no session id");
        }
        return backend;
    }

    /**
     * Waits until at least {@code waiters} statements wait for what the holder has (the limit is one only a failure reaches).
     *
     * @param holder session id of the session holding the lock
     * @param waiters minimum number of waiting sessions to observe
     * @param limit maximum time to wait before failing the test
     * @throws SQLException if querying the database lock views fails
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError if the database does not show that many waiters within the limit
     */
    public void awaitBlockedBy(long holder, int waiters, Duration limit) throws SQLException, InterruptedException {
        waiters(holder, waiters, limit, () -> false);
    }

    /**
     * For a waiter whose connection the test did not make: waits until the database shows a statement waiting for the holder, and answers its session id. Two waiters at once fail the
     * test.
     *
     * @param holder session id of the session holding the lock
     * @param limit maximum time to wait before failing the test
     * @return session id of the one waiting session
     * @throws SQLException if querying the database lock views fails
     * @throws InterruptedException if interrupted while waiting
     */
    public long awaitSoleWaiterBlockedBy(long holder, Duration limit) throws SQLException, InterruptedException {
        List<Long> found = waiters(holder, 1, limit, () -> false);
        assertTrue(found != null && found.size() == 1, () -> "one waiter was expected behind the holder " + holder + ", the database lists " + found);
        return Objects.requireNonNull(found).getFirst();
    }

    /**
     * Starts {@code task} on its own thread and returns when the database shows it waiting for the transaction that the calling thread has open on {@code transactional}. The
     * task goes on when the caller ends that transaction; it does not take part in it.
     *
     * @param <T> return type of the task
     * @param transactional data source bound to the active transaction manager
     * @param task what to run
     * @param limit the longest the wait may take
     * @return the future of the task
     * @throws SQLException if the database cannot be asked
     * @throws InterruptedException if interrupted while waiting
     * @throws IllegalStateException if the calling thread has no transaction open on {@code transactional}; the task is not started
     * @throws AssertionError if the task ends without waiting, or does not come to wait within the limit
     */
    public <T> Future<T> startBehind(DataSource transactional, Callable<T> task, Duration limit) throws SQLException, InterruptedException {
        return startBehind(backendOfThisTransaction(transactional), task, limit);
    }

    /** Starts {@code task} and returns when the session {@code holder} blocks it; a task that ends without waiting fails. */
    <T> Future<T> startBehind(long holder, Callable<T> task, Duration limit) throws SQLException, InterruptedException {
        Future<T> started = Parallel.start(task);
        if (waiters(holder, 1, limit, started::isDone) == null) {
            try {
                throw new AssertionError("the task ended without waiting for the held transaction; it answered " + started.get(limit.toNanos(), TimeUnit.NANOSECONDS));
            } catch (ExecutionException failed) {
                throw new AssertionError("the task failed without waiting for the held transaction: " + failed.getCause(), failed.getCause());
            } catch (TimeoutException impossible) {
                throw new AssertionError("a finished task has no result", impossible);
            }
        }
        return started;
    }

    /** Waits as {@link #awaitBlockedBy} does, but answers null as soon as {@code ended} says the awaited call is over: it will not come to wait. */
    @Nullable List<Long> waiters(long holder, int waiters, Duration limit, BooleanSupplier ended) throws SQLException, InterruptedException {
        String sql = product().dialect().blockedSessionsQuery(holder);
        Duration between = product().dialect().blockedSessionsRest();
        long start = System.nanoTime();
        while (true) {
            List<Long> found = backends(sql);
            if (found.size() >= waiters) {
                return found;
            }
            if (ended.getAsBoolean()) {
                return null;
            }
            assertTrue(System.nanoTime() - start < limit.toNanos(),
                    () -> "the database did not show " + waiters + " waiter(s) behind the session " + holder + " within " + limit);
            Thread.sleep(between);
        }
    }

    /**
     * The sessions the holder blocks now, in one look.
     *
     * @param holder session id of the session holding the lock
     * @return session ids currently blocked by {@code holder}
     * @throws SQLException if querying the database lock views fails
     */
    public List<Long> blockedBy(long holder) throws SQLException {
        return backends(product().dialect().blockedSessionsQuery(holder));
    }

    /** One connection may serve the looks of several threads, one at a time. */
    private synchronized List<Long> backends(String sql) throws SQLException {
        List<Long> found = new ArrayList<>();
        try (Connection connection = observer.getConnection(); Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                found.add(rows.getLong(1));
            }
        }
        return found;
    }
}
