// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** Cases: {@link DatabaseTransactionManager} preserves store failures on begin and turns lost commits into {@link DatabaseFailure#STORE_RESULT_UNKNOWN}. */
@VeridgerKind("UNIT")
class DatabaseTransactionManagerTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0880")
    void doBeginRethrowsDatabaseExceptionDirectly() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        DatabaseException preparing = new DatabaseException(DatabaseFailure.STORE_PREPARING, "preparing");
        when(dataSource.getConnection()).thenThrow(preparing);

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.getTransaction(new DefaultTransactionDefinition()));
        assertSame(preparing, thrown);
    }

    @Test
    void doBeginMapsPoolExhaustedWithHikariWaitingCount() throws SQLException {
        HikariDataSource pool = mock(HikariDataSource.class);
        HikariPoolMXBean mxBean = mock(HikariPoolMXBean.class);
        when(pool.getConnection()).thenThrow(new SQLTransientConnectionException("pool timeout"));
        when(pool.isWrapperFor(HikariDataSource.class)).thenReturn(true);
        when(pool.unwrap(HikariDataSource.class)).thenReturn(pool);
        when(pool.getHikariPoolMXBean()).thenReturn(mxBean);
        when(mxBean.getThreadsAwaitingConnection()).thenReturn(7);

        DatabaseTransactionManager manager = new DatabaseTransactionManager(pool);
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.getTransaction(new DefaultTransactionDefinition()));
        assertEquals(DatabaseFailure.STORE_POOL_EXHAUSTED, thrown.code());
        assertTrue(thrown.getMessage().contains("threadsAwaitingConnection=7"), thrown.getMessage());
    }

    @Test
    void doBeginMapsTransientConnectionWithCauseAsUnreachable() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLTransientConnectionException("lost", new SQLException("broken", "08006")));

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.getTransaction(new DefaultTransactionDefinition()));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, thrown.code());
    }

    @Test
    void doBeginMapsBareTransientConnectionOnNonHikariDataSourceAsUnreachable() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLTransientConnectionException("refused", "08001"));

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.getTransaction(new DefaultTransactionDefinition()));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, thrown.code());
        assertEquals("08001", thrown.sqlState());
    }

    @Test
    void doBeginMapsPlainSqlException() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        when(dataSource.getConnection()).thenThrow(new SQLException("connection closed", "08006"));

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.getTransaction(new DefaultTransactionDefinition()));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, thrown.code());
    }

    @Test
    void doCommitConvertsLostConnectionToResultUnknown() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        doThrow(new SQLException("connection lost", "08006")).when(connection).commit();

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        var status = manager.getTransaction(new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRED));
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.commit(status));
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, thrown.code());
        assertEquals(DatabaseException.Effect.UNKNOWN, thrown.effect());
    }

    // TODO-CASE a commit that ends in a statement timeout is reported with an unknown result
    @Test
    void doCommitConvertsATimeLimitToResultUnknown() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        doThrow(new SQLException("canceling statement due to statement timeout", "57014")).when(connection).commit();

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        var status = manager.getTransaction(new DefaultTransactionDefinition());
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.commit(status));
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, thrown.code());
        assertEquals(DatabaseException.Effect.UNKNOWN, thrown.effect());
    }

    @Test
    void doCommitLeavesNonUnreachableDatabaseExceptionAsIs() throws SQLException {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
        doThrow(new SQLException("duplicate", "23505")).when(connection).commit();

        DatabaseTransactionManager manager = new DatabaseTransactionManager(dataSource);
        DefaultTransactionStatus status = (DefaultTransactionStatus) manager.getTransaction(new DefaultTransactionDefinition());
        DatabaseException thrown = assertThrows(DatabaseException.class, () -> manager.commit(status));
        assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, thrown.code());
        assertEquals(DatabaseException.Effect.NONE, thrown.effect());
    }
}
