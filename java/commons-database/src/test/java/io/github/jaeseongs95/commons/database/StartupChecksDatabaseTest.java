// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseClock;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestDatabase;

/** What is asked of a database before it is used: its dialect, its encoding, its page size and its clock, on the server of the run. */
@DatabaseTest
class StartupChecksDatabaseTest {
    @Test
    void theConnectedDialectIsThatOfTheServerAndTheSameObjectEveryTime() {
        ConnectedDialect database = new ConnectedDialect(TestDatabase.pool());

        assertEquals(TestDatabase.product(), database.product());
        assertSame(database.dialect(), database.dialect());
    }

    @Test
    void theTestServerKeepsUtf8TextAndHasPagesLargeEnough() throws SQLException {
        try (Connection connection = TestDatabase.connect()) {
            connection.setAutoCommit(false);
            assertDoesNotThrow(() -> DataSourceFactory.verifyEncoding(connection));
            // The Db2 server of ../dev/test-db has 32K pages; a product without the probe is asked nothing.
            assertDoesNotThrow(() -> DataSourceFactory.verifyPageSize(connection, 32_768));
        }
    }

    @Test
    void aPageSizeTooSmallIsRefusedWhereTheProductHasPages() throws SQLException {
        try (Connection connection = TestDatabase.connect()) {
            connection.setAutoCommit(false);
            if (TestDatabase.product().dialect().pageSizeProbe().isPresent()) {
                TestTables.assertRefused(DatabaseFailure.DB_PAGE_SIZE_TOO_SMALL, () -> DataSourceFactory.verifyPageSize(connection, 65_536));
            } else {
                assertDoesNotThrow(() -> DataSourceFactory.verifyPageSize(connection, 65_536));
            }
        }
    }

    /** The test servers run in UTC. A dialect without a probe asks nothing, so only one with a probe can find the other clock. */
    @Test
    void theDatabaseClockReadsUtc() throws SQLException {
        SqlDialect dialect = TestDatabase.product().dialect();
        try (Connection connection = TestDatabase.connect()) {
            assertDoesNotThrow(() -> DatabaseClock.requireUtc(connection, Clock.systemUTC()));
            Clock nineHoursOn = Clock.offset(Clock.systemUTC(), Duration.ofHours(9));
            if (dialect.databaseTimeProbe().isPresent()) {
                TestTables.assertRefused(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, () -> DatabaseClock.requireUtc(connection, nineHoursOn));
            } else {
                assertDoesNotThrow(() -> DatabaseClock.requireUtc(connection, nineHoursOn));
            }
        }
    }
}
