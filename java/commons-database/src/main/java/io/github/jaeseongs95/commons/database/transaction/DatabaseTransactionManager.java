// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.io.Serial;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

import javax.sql.DataSource;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionStatus;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * Spring's {@link JdbcTransactionManager} configured with the translator that maps commit or rollback failures to {@code DatabaseException} reason codes. Transaction timeouts
 * are supplied by the application (for example {@code spring.transaction.default-timeout} via {@code TransactionManagerCustomizers} in {@link DatabaseTransactionConfiguration});
 * this class holds no fixed timeout value.
 *
 * <p>Waiting for a lock ends with the transaction timeout, reported as {@code STORE_TIMEOUT}. On begin, a connection acquisition failure is unwrapped to its corresponding
 * {@code DatabaseException} reason code (such as pool exhaustion or unreachable database) rather than Spring's generic {@code CannotCreateTransactionException}.
 */
@Slf4j
public final class DatabaseTransactionManager extends JdbcTransactionManager {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a transaction manager for {@code dataSource} configured with {@link SqlErrors#translator(DataSource)}.
     *
     * @param dataSource the managed data source
     */
    public DatabaseTransactionManager(DataSource dataSource) {
        super(dataSource);
        setExceptionTranslator(SqlErrors.translator(dataSource));
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        try {
            super.doBegin(transaction, definition);
        } catch (CannotCreateTransactionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof DatabaseException storeFailure) {
                throw storeFailure;
            }
            if (cause instanceof SQLTransientConnectionException exhausted) {
                throw SqlErrors.map(exhausted, waitingForConnection());
            }
            if (cause instanceof SQLException sqlFailure) {
                throw SqlErrors.map(sqlFailure, false);
            }
            throw failure;
        }
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        try {
            super.doCommit(status);
        } catch (DatabaseException failure) {
            throw SqlErrors.ofCommit(failure);
        }
    }

    /** How many are waiting behind this one, for the failure message; -1 when the data source is no Hikari pool (or wraps none) and so cannot say. */
    private int waitingForConnection() {
        DataSource source = obtainDataSource();
        try {
            if (!source.isWrapperFor(HikariDataSource.class)) {
                return -1;
            }
            return waitingIn(source.unwrap(HikariDataSource.class));
        } catch (SQLException unwrapFailed) {
            LOG.warn("The connection pool could not be queried for threads awaiting a connection.", unwrapFailed);
            return -1;
        }
    }

    /** The threads waiting in {@code pool}; the pool is owned by the caller and is never closed here. */
    private static int waitingIn(HikariDataSource pool) {
        var bean = pool.getHikariPoolMXBean(); // null until the pool has started
        return bean == null ? -1 : bean.getThreadsAwaitingConnection();
    }
}
