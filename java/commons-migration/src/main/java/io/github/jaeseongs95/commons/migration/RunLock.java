// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransactionRollbackException;
import java.sql.Statement;

import javax.sql.DataSource;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The row of {@code <table>_lock}, held by an open transaction of a connection of its own. A DDL statement commits the transaction that runs it and releases its locks, but no lock of
 * another connection, so this one lasts until the run ends.
 */
@Slf4j
final class RunLock {
    private final Connection connection;
    private final MigrationTarget target;
    private final boolean autoCommit;

    private RunLock(Connection connection, MigrationTarget target, boolean autoCommit) {
        this.connection = connection;
        this.target = target;
        this.autoCommit = autoCommit;
    }

    /**
     * Takes a second connection of the data source, not the one the thread keeps for the run, and locks the row; waits as long as the database waits for a row lock.
     *
     * @throws IllegalStateException when the data source gives the connection of the run again
     * @throws MigrationException when the row is not had: {@link MigrationCode#CONCURRENT_RUNNER} when the wait for it ended, else {@link MigrationCode#FAILED}
     */
    static RunLock take(DataSource dataSource, MigrationTarget target) {
        Connection connection;
        try {
            connection = dataSource.getConnection();
        } catch (SQLException failure) {
            throw failed(target, "No second connection could be had for the run lock of ", failure);
        }
        if (TransactionSynchronizationManager.getResource(dataSource) instanceof ConnectionHolder run && run.getConnection() == connection) {
            // Not closed: it is the connection of the run.
            throw new IllegalStateException("A database whose DDL commits at once needs a data source that gives a second connection for the run lock.");
        }
        @Nullable RunLock lock = null;
        try {
            lock = new RunLock(connection, target, connection.getAutoCommit());
            lock.lock();
            return lock;
        } catch (SQLException failure) {
            if (lock == null) {
                close(connection, failure);
            } else {
                lock.release();
            }
            if (notHadInTime(failure)) {
                throw new MigrationException(MigrationCode.CONCURRENT_RUNNER, "Another runner holds the run lock of " + target.location() + "; nothing was applied.", failure);
            }
            throw failed(target, "The run lock could not be taken for ", failure);
        } catch (RuntimeException | Error failure) {
            close(connection, failure);
            throw failure;
        }
    }

    private void lock() throws SQLException {
        if (autoCommit) {
            connection.setAutoCommit(false);
        }
        try (Statement statement = connection.createStatement()) {
            if (statement.executeUpdate(new HistoryTable(target).takeLock()) != 1) {
                throw new SQLException("The row of the run lock is not in " + target.schema() + "." + target.lockName() + ".");
            }
        }
    }

    /**
     * Whether the database ended the wait for the lock: a timeout or a rollback for a lock (SQL states of class 40, Db2's 57033, H2's HYT00), or error 1205 of MariaDB and MySQL,
     * which their drivers give no class of their own.
     */
    private static boolean notHadInTime(SQLException failure) {
        String state = failure.getSQLState();
        return failure instanceof SQLTimeoutException || failure instanceof SQLTransactionRollbackException || failure.getErrorCode() == 1205
                || state != null && (state.startsWith("40") || state.equals("57033") || state.equals("HYT00"));
    }

    private static MigrationException failed(MigrationTarget target, String what, SQLException failure) {
        return new MigrationException(MigrationCode.FAILED, what + target.location() + "; nothing was applied.", failure);
    }

    /** Ends the transaction of the lock and gives the connection back. A failure here changes nothing the run did, so it is logged and not thrown. */
    void release() {
        try (connection) {
            connection.rollback();
            if (autoCommit) {
                connection.setAutoCommit(true);
            }
        } catch (SQLException failure) {
            LOG.warn("The run lock of {} was not released cleanly; the database releases it when the connection ends.", target.location(), failure);
        }
    }

    private static void close(Connection connection, Throwable failure) {
        try {
            connection.close();
        } catch (SQLException notClosed) {
            failure.addSuppressed(notClosed);
        }
    }
}
