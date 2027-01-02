// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.Parallel;

/**
 * A transaction on a connection of its own that a test holds open across the work of others, such as to take a lock that the product then waits for. The test says when it commits or
 * rolls back, so the order of the two sides is the order of its statements; closing without either rolls back. Nothing is repeated and every failure reaches the test.
 */
public final class HeldTransaction implements AutoCloseable {
    private final Connection connection;
    private final JdbcClient client;
    /** Whether the connection was borrowed here and is closed here; a connection of the caller gets its auto-commit back instead. */
    private final boolean borrowed;
    private final boolean autoCommit;
    private boolean ended;

    private HeldTransaction(Connection connection, boolean borrowed, boolean autoCommit) {
        this.connection = connection;
        this.borrowed = borrowed;
        this.autoCommit = autoCommit;
        this.client = JdbcClient.create(new SingleConnectionDataSource(connection, true));
    }

    /**
     * Borrows a connection of {@code dataSource} and begins a transaction on it; closing the transaction closes the connection.
     *
     * @param dataSource source of the connection
     * @return the open transaction
     * @throws SQLException if the connection cannot be opened
     */
    public static HeldTransaction on(DataSource dataSource) throws SQLException {
        Connection connection = dataSource.getConnection();
        try {
            connection.setAutoCommit(false);
        } catch (SQLException failure) {
            try {
                connection.close();
            } catch (SQLException notClosed) {
                failure.addSuppressed(notClosed);
            }
            throw failure;
        }
        return new HeldTransaction(connection, true, true);
    }

    /**
     * Begins a transaction on a connection of the caller, which stays the caller's: closing the transaction does not close it and gives it its auto-commit back.
     *
     * @param connection an open connection with no transaction of its own under way
     * @return the open transaction
     * @throws SQLException if the transaction cannot be begun
     */
    public static HeldTransaction on(Connection connection) throws SQLException {
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        return new HeldTransaction(connection, false, autoCommit);
    }

    /**
     * The connection of the transaction, for code that takes one; it is not for the test to commit on.
     *
     * @return the connection
     */
    public Connection connection() {
        return connection;
    }

    /**
     * A statement of this transaction.
     *
     * @param sql fixed SQL
     * @return the statement
     */
    public JdbcClient.StatementSpec sql(@Untainted String sql) {
        return client.sql(sql);
    }

    /**
     * The session id of this transaction, as the views of waiting locks name it.
     *
     * @return the id
     * @throws SQLException if the database cannot be asked
     */
    public long backend() throws SQLException {
        DatabaseProduct product = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName());
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(product.dialect().sessionIdQuery())) {
            SessionLock.requireRow(rows);
            return rows.getLong(1);
        }
    }

    /**
     * Starts {@code task} on its own thread and returns when the database shows it waiting for this transaction. The task goes on when the test ends the transaction.
     *
     * @param <T> return type of the task
     * @param locks observer of the database
     * @param limit the longest the wait may take
     * @param task what to run
     * @return the future of the task
     * @throws SQLException if the database cannot be asked
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError if the task ends without waiting, or does not come to wait within the limit
     */
    public <T> Future<T> startBehind(LockWaits locks, Duration limit, Callable<T> task) throws SQLException, InterruptedException {
        long holder = backend();
        Future<T> started = Parallel.start(task);
        if (locks.waiters(holder, 1, limit, started::isDone) == null) {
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

    /**
     * Commits.
     *
     * @throws SQLException if the database refuses
     */
    public void commit() throws SQLException {
        connection.commit();
        ended = true;
    }

    /**
     * Rolls back.
     *
     * @throws SQLException if the database refuses
     */
    public void rollback() throws SQLException {
        connection.rollback();
        ended = true;
    }

    /**
     * Rolls back a transaction that was neither committed nor rolled back.
     *
     * @throws SQLException if the database refuses
     */
    @Override
    public void close() throws SQLException {
        if (borrowed) {
            try (connection) {
                rollbackIfOpen();
            }
        } else {
            rollbackIfOpen();
            connection.setAutoCommit(autoCommit);
        }
    }

    private void rollbackIfOpen() throws SQLException {
        if (!ended) {
            connection.rollback();
            ended = true;
        }
    }
}
