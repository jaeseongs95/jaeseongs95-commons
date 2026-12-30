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
 * Spring's {@link JdbcTransactionManager} with the translator that gives a failure of commit or rollback its {@code DatabaseException} reason, and nothing else. The time every transaction has (no
 * statement of it starts past that, and a statement is cut when the time left is over, JDBC's query timeout) is the application's setting, {@code spring.transaction.default-timeout},
 * which Boot's {@code TransactionManagerCustomizers} sets on this manager ({@link DatabaseTransactionConfiguration}); this class holds no number.
 *
 * <p>Waiting for a lock has no limit of its own: it ends with the transaction's time and the statement's cut is a {@code STORE_TIMEOUT}. The one thing
 * it adds to Spring's behavior is on begin: a connection that cannot be had is the store failure itself, with its code (the database is still being prepared,
 * the pool is exhausted); Spring would hide it behind a generic {@code CannotCreateTransactionException}.
 */
@Slf4j
public final class DatabaseTransactionManager extends JdbcTransactionManager {
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a transaction manager for {@code dataSource} configured with {@link SqlErrors#translator(DataSource)}.
     *
     * @param dataSource the store's data source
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
            LOG.warn("The pool of the store could not be asked how many threads wait for a connection.", unwrapFailed);
            return -1;
        }
    }

    /** The threads waiting in {@code pool}, which the data source lends and this manager only asks: it is the store's own pool, never closed here. */
    private static int waitingIn(HikariDataSource pool) {
        var bean = pool.getHikariPoolMXBean(); // null until the pool has started
        return bean == null ? -1 : bean.getThreadsAwaitingConnection();
    }
}
