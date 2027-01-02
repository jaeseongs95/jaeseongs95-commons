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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** A database whose clock is not in UTC is refused; the answers of the database are a stand-in, since the tests have no database of another zone. */
@VeridgerKind("UNIT")
class DatabaseClockTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-03-04T05:06:07Z"), ZoneOffset.UTC);

    /** A connection to a MariaDB database whose clock reads {@code local}. */
    private static Connection database(@Nullable LocalDateTime local) throws SQLException {
        Connection connection = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        Statement statement = mock(Statement.class);
        PreparedStatement prepared = mock(PreparedStatement.class);
        ResultSet row = mock(ResultSet.class);
        when(connection.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn("MariaDB");
        when(connection.getAutoCommit()).thenReturn(false);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);
        when(connection.prepareStatement(anyString())).thenReturn(prepared);
        when(prepared.executeQuery()).thenReturn(row);
        when(row.next()).thenReturn(true, false);
        when(row.getObject(1, LocalDateTime.class)).thenReturn(local);
        return connection;
    }

    private static DataSource source(Connection connection) {
        return new SingleConnectionDataSource(connection, true);
    }

    /** A tolerance of a quarter of an hour, the smallest step between two zones. */
    private static final Duration ZONE_STEP = Duration.ofMinutes(15);

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0826")
    @ValueSource(strings = {"2026-03-04T14:06:07", "2026-03-04T00:06:07", "2026-03-04T05:21:07", "2026-03-04T04:51:07"})
    void aClockThatIsATimeZoneAwayIsRefused(String local) throws SQLException {
        try (Connection connection = database(LocalDateTime.parse(local))) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(source(connection), NOW, ZONE_STEP));

            assertEquals(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, refused.code());
            verify(connection).rollback();
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0827")
    @ValueSource(strings = {"2026-03-04T05:06:07", "2026-03-04T05:07:07", "2026-03-04T05:21:06", "2026-03-04T04:51:08"})
    void aClockWithinFourteenMinutesFiftyNineSecondsIsAccepted(String local) throws SQLException {
        try (Connection connection = database(LocalDateTime.parse(local))) {
            assertDoesNotThrow(() -> DatabaseClock.requireUtc(source(connection), NOW, ZONE_STEP));
            verify(connection).rollback();
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0337")
    @CsvSource({"2026-03-04T05:07:07, false", "2026-03-04T05:05:07, false", "2026-03-04T05:07:06, true", "2026-03-04T05:05:08, true"})
    void theDefaultToleranceIsAMinute(String local, boolean accepted) throws SQLException {
        try (Connection connection = database(LocalDateTime.parse(local))) {
            if (accepted) {
                assertDoesNotThrow(() -> DatabaseClock.requireUtc(source(connection), NOW));
            } else {
                assertEquals(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(source(connection), NOW)).code());
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0338")
    void theCallersTransactionIsNotRolledBack() throws SQLException {
        try (Connection connection = database(LocalDateTime.parse("2026-03-04T05:06:07"))) {
            DataSource source = source(connection);
            new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(_ -> {
                DatabaseClock.requireUtc(source, NOW);
                try {
                    verify(connection, never()).rollback();
                } catch (SQLException impossible) {
                    throw new IllegalStateException(impossible);
                }
            });
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0339")
    @ValueSource(strings = {"Asia/Seoul", "Europe/London", "America/New_York", "+00:15"})
    void aJvmZoneThatIsNotUtcIsRefused(String zone) {
        assertEquals(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtcZone(ZoneId.of(zone))).code());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0340")
    @ValueSource(strings = {"UTC", "Etc/UTC", "Z", "GMT"})
    void aJvmZoneOfUtcIsAccepted(String zone) {
        assertDoesNotThrow(() -> DatabaseClock.requireUtcZone(ZoneId.of(zone)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0828")
    void nullProbeValueIsRefusedAsStoreFailure() throws SQLException {
        try (Connection connection = database(null)) {
            DatabaseException failure = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(source(connection), NOW));
            assertEquals(DatabaseFailure.STORE_FAILURE, failure.code());
            verify(connection).rollback();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0829")
    void probeFailureRollsBackAndMapsViaSqlErrors() throws SQLException {
        Connection connection = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        PreparedStatement prepared = mock(PreparedStatement.class);
        when(connection.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn("MariaDB");
        when(connection.getAutoCommit()).thenReturn(false);
        when(connection.prepareStatement(anyString())).thenReturn(prepared);
        when(prepared.executeQuery()).thenThrow(new SQLException("broken", "08006"));

        DatabaseException failure = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(source(connection), NOW));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, failure.code());
        verify(connection).rollback();
    }

    // TODO-CASE 시간대 거절 세부에 JVM인지 DB인지와 그 차이를 실음
    @Test
    void aRefusedZoneSaysWhetherTheJvmOrTheDatabaseIsOffAndByHowMuch() throws SQLException {
        DatabaseException jvm = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtcZone(ZoneId.of("Asia/Seoul")));
        assertEquals("JVM", jvm.details().get("source"));
        assertEquals("Asia/Seoul", jvm.details().get("zone"));
        try (Connection connection = database(LocalDateTime.parse("2026-03-04T14:06:07"))) {
            DatabaseException database = assertThrows(DatabaseException.class, () -> DatabaseClock.requireUtc(source(connection), NOW));
            assertEquals("DATABASE", database.details().get("source"));
            assertEquals(Duration.ofHours(9), database.details().get("offset"));
        }
    }

    // TODO-CASE 프로세스 시작에 JVM 기본 시간대를 UTC로 바꿈
    @Test
    @ResourceLock(Resources.TIME_ZONE)
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void theJvmZoneIsMadeUtcAndThePropertyAgrees() {
        TimeZone before = TimeZone.getDefault();
        String propertyBefore = System.getProperty("user.timezone");
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            System.setProperty("user.timezone", "America/New_York");

            DatabaseClock.useUtcAsTheJvmZone();

            assertEquals("UTC", System.getProperty("user.timezone"));
            assertDoesNotThrow(DatabaseClock::requireUtcJvm);
        } finally {
            TimeZone.setDefault(before);
            if (propertyBefore == null) {
                System.clearProperty("user.timezone");
            } else {
                System.setProperty("user.timezone", propertyBefore);
            }
        }
    }
}
