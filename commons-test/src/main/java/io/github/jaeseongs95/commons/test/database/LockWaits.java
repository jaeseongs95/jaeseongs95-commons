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

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * How a test that makes two transactions overlap sees, from the database, that one of them waits for a row lock of the other. The question is always about the holder the test
 * itself made: the backend identifier of the holder's connection ({@link #backendOf}) is taken from that connection
 * (a connection the test holds, or the transaction the holder's code runs in), and the wait that counts is one that the database says this holder blocks. A wait of some other
 * connection on the same server (another test, another class) blocks on someone else and is not counted, so it can never make a test pass that has not seen its own wait.
 *
 * <p>The waiter's connection is borrowed by the service from the pool and its identifier is not known to the test; that is why the holder is what is named. The observing
 * statement runs on a connection of its own, borrowed from the shared pool for each look, which is neither the holder's nor the waiter's.
 *
 * <p>The catalog that names who blocks whom is the database product's ({@code SessionQueries}). The loop waits on that condition, not on a clock: the pause between two looks is a short sleep
 * (no spinning: a test machine may have one CPU), and the deadline is only ever reached by a failure.
 */
public final class LockWaits {
    private static final Duration POLL = Duration.ofMillis(10);

    private LockWaits() {
    }

    /**
     * The short rest between two looks of a loop that waits for a condition (a sleep, not a spin: a test machine may have one CPU); an interrupt ends the wait.
     *
     * @throws InterruptedException if the thread is interrupted while sleeping
     */
    public static void pause() throws InterruptedException {
        Thread.sleep(POLL);
    }

    /**
     * The backend identifier of a connection the test holds itself (the holder of a lock the test took with it).
     *
     * @param connection open JDBC connection held by the test
     * @return database session/backend identifier for {@code connection}
     * @throws SQLException if querying the session identifier fails
     */
    public static long backendOf(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(SessionQueries.ownSession(TestDatabase.product()))) {
            assertTrue(rows.next(), "the database gave no backend identifier");
            return rows.getLong(1);
        }
    }

    /**
     * The backend identifier of the connection the transaction of the calling thread runs on: for a holder whose connection is the pool's, taken inside the transaction that holds
     * the lock (the statement joins the transaction of {@code dataSource}, the one the transaction manager was made with, and runs on its connection). Called outside such a
     * transaction it would answer for some other connection, so it fails instead.
     *
     * @param dataSource data source bound to the active transaction manager
     * @return database session/backend identifier for the active transaction's connection
     */
    public static long backendOfThisTransaction(DataSource dataSource) {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.hasResource(dataSource)) {
            throw new IllegalStateException("the holder's backend is taken inside the transaction that holds the lock, on the data source of its transaction manager");
        }
        Long backend = new JdbcTemplate(dataSource).queryForObject(SessionQueries.ownSession(TestDatabase.product()), Long.class);
        if (backend == null) {
            throw new IllegalStateException("the database gave no backend identifier");
        }
        return backend;
    }

    /**
     * Waits, on the condition and not on a clock, until some statement waits for a lock the holder has (a deadline only a failure reaches: then the test fails with
     * {@code failure}). Each look borrows a connection of its own from the shared pool, which is neither the holder's nor the waiter's.
     *
     * @param holder backend identifier of the session holding the lock
     * @param limit maximum time to wait before failing the test
     * @param failure assertion failure message if the deadline is reached
     * @throws SQLException if querying the database lock views fails
     * @throws InterruptedException if interrupted while waiting
     */
    public static void awaitWaiterBlockedBy(long holder, Duration limit, String failure) throws SQLException, InterruptedException {
        awaitWaitersBlockedBy(holder, 1, limit, failure);
    }

    /**
     * Waits as {@link #awaitWaiterBlockedBy} does until at least {@code waiters} statements wait for what the holder has.
     *
     * @param holder backend identifier of the session holding the lock
     * @param waiters minimum number of waiting sessions to observe
     * @param limit maximum time to wait before failing the test
     * @param failure assertion failure message if the deadline is reached
     * @throws SQLException if querying the database lock views fails
     * @throws InterruptedException if interrupted while waiting
     */
    public static void awaitWaitersBlockedBy(long holder, int waiters, Duration limit, String failure) throws SQLException, InterruptedException {
        String sql = SessionQueries.blockedBy(TestDatabase.product(), holder); // the product is asked once, not at every look
        Duration between = SessionQueries.betweenLooks(TestDatabase.product());
        long start = System.nanoTime();
        while (backends(sql).size() < waiters) {
            assertTrue(System.nanoTime() - start < limit.toNanos(), failure);
            Thread.sleep(between);
        }
    }

    /**
     * For a waiter whose connection the test did not make (a runner that opens its own): waits, on the condition and not on a clock, until exactly one statement waits for a lock the
     * holder has, and answers that statement's backend identifier, which the database names. The holder is the test's own connection, so the waiter found is one that the holder blocks and
     * no other connection's; two waiters at once fail the test (a deadline only a failure reaches: then it fails with {@code failure}).
     *
     * @param holder backend identifier of the session holding the lock
     * @param limit maximum time to wait before failing the test
     * @param failure assertion failure message if the deadline is reached
     * @return backend identifier of the single waiting session
     * @throws SQLException if querying the database lock views fails
     * @throws InterruptedException if interrupted while waiting
     */
    public static long awaitWaiterBackendBlockedBy(long holder, Duration limit, String failure) throws SQLException, InterruptedException {
        String sql = SessionQueries.blockedBy(TestDatabase.product(), holder);
        Duration between = SessionQueries.betweenLooks(TestDatabase.product());
        long start = System.nanoTime();
        while (true) {
            List<Long> waiters = backends(sql);
            if (waiters.size() == 1) {
                return waiters.getFirst();
            }
            assertTrue(waiters.isEmpty(), "one waiter was expected behind the holder " + holder + ", the database lists " + waiters);
            assertTrue(System.nanoTime() - start < limit.toNanos(), failure);
            Thread.sleep(between);
        }
    }

    /**
     * The backends the holder blocks now, in one look.
     *
     * @param holder backend identifier of the session holding the lock
     * @return list of backend identifiers currently blocked by {@code holder}
     */
    public static List<Long> blockedBy(long holder) {
        try {
            return backends(SessionQueries.blockedBy(TestDatabase.product(), holder));
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static List<Long> backends(String sql) throws SQLException {
        List<Long> found = new ArrayList<>();
        try (Connection observer = TestDatabase.connect(); Statement statement = observer.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                found.add(rows.getLong(1));
            }
        }
        return found;
    }
}
