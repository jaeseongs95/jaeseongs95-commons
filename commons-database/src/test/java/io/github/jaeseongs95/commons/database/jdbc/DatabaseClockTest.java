// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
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

import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/** A database whose clock is not in UTC is refused; the answers of the database are a stand-in, since the tests have no database of another zone. */
class DatabaseClockTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-03-04T05:06:07Z"), ZoneOffset.UTC);

    /** A connection to a MariaDB database whose clock reads {@code local}. */
    private static Connection database(String local) throws SQLException {
        Connection connection = mock(Connection.class, RETURNS_DEEP_STUBS);
        Statement statement = mock(Statement.class);
        PreparedStatement prepared = mock(PreparedStatement.class);
        ResultSet row = mock(ResultSet.class);
        when(connection.getMetaData().getDatabaseProductName()).thenReturn("MariaDB");
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);
        when(connection.prepareStatement(anyString())).thenReturn(prepared);
        when(prepared.executeQuery()).thenReturn(row);
        when(row.next()).thenReturn(true, false);
        when(row.getObject(1, LocalDateTime.class)).thenReturn(LocalDateTime.parse(local));
        return connection;
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-03-04T14:06:07", "2026-03-04T00:06:07", "2026-03-04T05:21:07"})
    void aClockThatIsATimeZoneAwayIsRefused(String local) throws SQLException {
        try (Connection connection = database(local)) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(connection, NOW));

            assertEquals(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, refused.code());
        }
    }

    @Test
    void aClockInUtcThatIsALittleOffIsAccepted() throws SQLException {
        try (Connection connection = database("2026-03-04T05:07:07")) {
            assertDoesNotThrow(() -> DatabaseClock.requireUtc(connection, NOW));
        }
    }
}
