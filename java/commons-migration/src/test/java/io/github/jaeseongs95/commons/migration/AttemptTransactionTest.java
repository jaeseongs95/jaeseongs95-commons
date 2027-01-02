// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the transaction of an attempt leaves on the thread when it cannot be set up. */
@VeridgerKind("MIG")
class AttemptTransactionTest {
    private static final class Unreachable extends AbstractDataSource {
        @Override
        public Connection getConnection() throws SQLException {
            throw new SQLException("unreachable", "08001");
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return getConnection();
        }
    }

    // TODO-CASE a connection that cannot be had after the transaction began leaves no transaction bound to the thread
    @Test
    void aConnectionThatCannotBeHadLeavesNoTransaction() {
        JdbcDataSource other = new JdbcDataSource();
        other.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        DataSourceTransactionManager manager = new DataSourceTransactionManager(other);

        assertThrows(CannotGetJdbcConnectionException.class, () -> AttemptTransaction.begin(manager, new Unreachable(), "migration V1"));

        assertFalse(TransactionSynchronizationManager.hasResource(other));
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
    }
}
