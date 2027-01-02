// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

/** A transaction of the caller's manager on the runner's data source. */
final class AttemptTransaction {
    private final PlatformTransactionManager manager;
    private final DataSource dataSource;
    private final TransactionDefinition definition;
    private TransactionStatus status;
    private Connection connection;

    private AttemptTransaction(PlatformTransactionManager manager, DataSource dataSource, TransactionDefinition definition, TransactionStatus status) {
        this.manager = manager;
        this.dataSource = dataSource;
        this.definition = definition;
        this.status = status;
        this.connection = boundConnection();
    }

    static AttemptTransaction begin(PlatformTransactionManager manager, DataSource dataSource, String name) {
        DefaultTransactionDefinition definition = new DefaultTransactionDefinition();
        definition.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        definition.setName(name);
        return new AttemptTransaction(manager, dataSource, definition, manager.getTransaction(definition));
    }

    /**
     * The connection of the transaction. A manager of another data source, and a connection that cannot be had, are refused here, with the transaction rolled back: a transaction
     * left open would stay bound to the thread.
     */
    private Connection boundConnection() {
        try {
            Connection bound = DataSourceUtils.getConnection(dataSource);
            boolean transactional = DataSourceUtils.isConnectionTransactional(bound, dataSource);
            DataSourceUtils.releaseConnection(bound, dataSource);
            if (!transactional) {
                throw new IllegalStateException("The transaction manager does not bind its transactions to the data source of the migration.");
            }
            return bound;
        } catch (Throwable failure) {
            rollbackAfter(failure);
            throw failure;
        }
    }

    Connection connection() {
        return connection;
    }

    void commit() {
        manager.commit(status);
    }

    void commitAndContinue() {
        manager.commit(status);
        status = manager.getTransaction(definition);
        connection = boundConnection();
    }

    /** Rolls back unless the transaction has ended already. */
    void rollback() {
        if (!status.isCompleted()) {
            manager.rollback(status);
        }
    }

    /** {@link #rollback} after a failure, which keeps the failure of the rollback with it. */
    void rollbackAfter(Throwable failure) {
        try {
            rollback();
        } catch (RuntimeException rollback) {
            // The manager wraps what the connection said; the connection's own failure is the one to keep.
            failure.addSuppressed(rollback.getCause() instanceof SQLException cause ? cause : rollback);
        }
    }
}
