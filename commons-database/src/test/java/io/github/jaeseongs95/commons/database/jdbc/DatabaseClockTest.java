// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** A database whose clock is not in UTC is refused; the answers of the database are a stand-in, since the tests have no database of another zone. */
class DatabaseClockTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-03-04T05:06:07Z"), ZoneOffset.UTC);

    /** A connection to a MariaDB database whose clock reads {@code local}. */
    private static Connection database(String productName, LocalDateTime local, boolean autoCommit) throws SQLException {
        Connection connection = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        Statement statement = mock(Statement.class);
        PreparedStatement prepared = mock(PreparedStatement.class);
        ResultSet row = mock(ResultSet.class);
        when(connection.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn(productName);
        when(connection.getAutoCommit()).thenReturn(autoCommit);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);
        when(connection.prepareStatement(anyString())).thenReturn(prepared);
        when(prepared.executeQuery()).thenReturn(row);
        when(row.next()).thenReturn(true, false);
        when(row.getObject(1, LocalDateTime.class)).thenReturn(local);
        return connection;
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-03-04T14:06:07", "2026-03-04T00:06:07", "2026-03-04T05:21:07", "2026-03-04T04:51:07"})
    void aClockThatIsATimeZoneAwayIsRefused(String local) throws SQLException {
        try (Connection connection = database("MariaDB", LocalDateTime.parse(local), false)) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(connection, NOW));

            assertEquals(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, refused.code());
            verify(connection).rollback();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-03-04T05:06:07", "2026-03-04T05:07:07", "2026-03-04T05:21:06", "2026-03-04T04:51:08"})
    void aClockWithinFourteenMinutesFiftyNineSecondsIsAccepted(String local) throws SQLException {
        try (Connection connection = database("MariaDB", LocalDateTime.parse(local), false)) {
            assertDoesNotThrow(() -> DatabaseClock.requireUtc(connection, NOW));
            verify(connection).rollback();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"PostgreSQL", "Oracle"})
    void productWithoutTimeProbeSkipsQuery(String productName) throws SQLException {
        Connection connection = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn(productName);

        assertDoesNotThrow(() -> DatabaseClock.requireUtc(connection, NOW));
        verify(connection, never()).createStatement();
        verify(connection, never()).prepareStatement(anyString());
    }

    @Test
    void nullProbeValueIsRefusedAsStoreFailure() throws SQLException {
        try (Connection connection = database("MariaDB", null, false)) {
            DatabaseException failure = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(connection, NOW));
            assertEquals(DatabaseFailure.STORE_FAILURE, failure.code());
            verify(connection).rollback();
        }
    }

    @Test
    void probeFailureRollsBackAndMapsViaSqlErrors() throws SQLException {
        Connection connection = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        PreparedStatement prepared = mock(PreparedStatement.class);
        when(connection.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn("MariaDB");
        when(connection.getAutoCommit()).thenReturn(false);
        when(connection.prepareStatement(anyString())).thenReturn(prepared);
        when(prepared.executeQuery()).thenThrow(new SQLException("broken", "08006"));

        DatabaseException failure = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(connection, NOW));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, failure.code());
        verify(connection).rollback();
    }
}
