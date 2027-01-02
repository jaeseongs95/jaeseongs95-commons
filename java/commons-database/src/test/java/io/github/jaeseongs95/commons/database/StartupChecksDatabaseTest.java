// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseClock;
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
    void theTestServerKeepsUtf8TextAndHasPagesLargeEnough() {
        assertDoesNotThrow(() -> DataSourceFactory.verifyEncoding(TestDatabase.pool()));
        // The Db2 server of ../dev/test-db has 32K pages; a product without the probe is asked nothing.
        assertDoesNotThrow(() -> DataSourceFactory.verifyPageSize(TestDatabase.pool(), 32_768));
    }

    @Test
    void aPageSizeTooSmallIsRefusedWhereTheProductHasPages() {
        if (TestDatabase.product().dialect().pageSizeProbe().isPresent()) {
            TestTables.assertRefused(DatabaseFailure.DB_PAGE_SIZE_TOO_SMALL, () -> DataSourceFactory.verifyPageSize(TestDatabase.pool(), 65_536));
        } else {
            assertDoesNotThrow(() -> DataSourceFactory.verifyPageSize(TestDatabase.pool(), 65_536));
        }
    }

    // TODO-CASE the server of the run is the product its URL names and not older than the oldest version accepted
    @Test
    void theTestServerIsTheProductOfItsUrlInAnAcceptedVersion() {
        assertDoesNotThrow(() -> DataSourceFactory.requireProduct(TestDatabase.pool(), TestDatabase.config(1).jdbcUrl(), 0));
        TestTables.assertRefused(DatabaseFailure.DB_VERSION_TOO_OLD, () -> DataSourceFactory.requireProduct(TestDatabase.pool(), TestDatabase.config(1).jdbcUrl(), 999));
    }

    /** The test servers run in UTC, and every product answers with the local time of its session. */
    @Test
    void theDatabaseClockReadsUtc() {
        assertDoesNotThrow(() -> DatabaseClock.requireUtc(TestDatabase.pool(), Clock.systemUTC()));
        Clock nineHoursOn = Clock.offset(Clock.systemUTC(), Duration.ofHours(9));
        TestTables.assertRefused(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, () -> DatabaseClock.requireUtc(TestDatabase.pool(), nineHoursOn));
    }

    // TODO-CASE the identifier collation is read on the products that have a check and answered as not checked on the others
    @Test
    void theIdentifierCollationIsExactOrAnsweredAsNotChecked() throws SQLException {
        try (Connection connection = TestDatabase.connect()) {
            IdentifierCollation.Answer expected = TestDatabase.product() == DatabaseProduct.POSTGRESQL ? IdentifierCollation.Answer.EXACT : IdentifierCollation.Answer.NOT_CHECKED;
            assertEquals(expected, IdentifierCollation.require(connection));
        }
    }

    // TODO-CASE a column with a nondeterministic collation of a PostgreSQL schema is refused by its name
    @Test
    void aNondeterministicColumnIsRefusedOnPostgresql() throws SQLException {
        if (TestDatabase.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
        try (Connection connection = TestDatabase.connect()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA collation_probe");
                statement.execute("SET LOCAL search_path TO collation_probe");
                statement.execute("CREATE COLLATION ignoring_case (provider = icu, locale = 'und-u-ks-level2', deterministic = false)");
                statement.execute("CREATE TABLE account (name VARCHAR(32) COLLATE ignoring_case)");

                DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(connection));

                assertEquals(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, refused.code());
                assertTrue(refused.getMessage().endsWith("account.name"), refused.getMessage());
            } finally {
                connection.rollback();
            }
        }
    }
}
