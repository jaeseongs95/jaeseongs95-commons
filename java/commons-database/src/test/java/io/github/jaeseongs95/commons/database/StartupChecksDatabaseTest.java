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
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseClock;
import io.github.jaeseongs95.commons.test.database.EnabledOnDatabase;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.TestSql;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;

/** What is asked of a database before it is used: its dialect, its encoding, its page size and its clock, on the server of the run. */
@DatabaseTest
@VeridgerKind("INT")
class StartupChecksDatabaseTest {
    @Test
    @VeridgerCase("CF-TC-INT-0107")
    void theConnectedDialectIsThatOfTheServerAndTheSameObjectEveryTime(DatabaseLease lease) {
        ConnectedDialect database = new ConnectedDialect(lease.owner());

        assertEquals(lease.product(), database.product());
        assertSame(database.dialect(), database.dialect());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0108")
    void theTestServerKeepsUtf8TextAndHasPagesLargeEnough(DatabaseLease lease) {
        assertDoesNotThrow(() -> DataSourceFactory.verifyEncoding(lease.owner()));
        // The Db2 server of ../dev/test-db has 32K pages; a product without the probe is asked nothing.
        assertDoesNotThrow(() -> DataSourceFactory.verifyPageSize(lease.owner(), 32_768));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0109")
    void aPageSizeTooSmallIsRefusedWhereTheProductHasPages(DatabaseLease lease) {
        if (lease.product().dialect().pageSizeProbe().isPresent()) {
            TestTables.assertRefused(DatabaseFailure.DB_PAGE_SIZE_TOO_SMALL, () -> DataSourceFactory.verifyPageSize(lease.owner(), 65_536));
        } else {
            assertDoesNotThrow(() -> DataSourceFactory.verifyPageSize(lease.owner(), 65_536));
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0019")
    void theTestServerIsTheProductOfItsUrlInAnAcceptedVersion(DatabaseLease lease) {
        assertDoesNotThrow(() -> DataSourceFactory.requireProduct(lease.owner(), lease.config(1).jdbcUrl(), 0));
        TestTables.assertRefused(DatabaseFailure.DB_VERSION_TOO_OLD, () -> DataSourceFactory.requireProduct(lease.owner(), lease.config(1).jdbcUrl(), 999));
    }

    /** The test servers run in UTC, and every product answers with the local time of its session. */
    @Test
    @VeridgerCase("CF-TC-INT-0110")
    void theDatabaseClockReadsUtc(DatabaseLease lease) {
        assertDoesNotThrow(() -> DatabaseClock.requireUtc(lease.owner(), Clock.systemUTC()));
        Clock nineHoursOn = Clock.offset(Clock.systemUTC(), Duration.ofHours(9));
        TestTables.assertRefused(DatabaseFailure.DB_TIME_ZONE_NOT_UTC, () -> DatabaseClock.requireUtc(lease.owner(), nineHoursOn));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0020")
    void theIdentifierCollationOfTheTestDatabaseIsExact(DatabaseLease lease) throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            assertEquals(IdentifierCollation.Answer.EXACT, IdentifierCollation.require(new SingleConnectionDataSource(connection, true)));
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0021")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "the test makes a nondeterministic collation, which is PostgreSQL DDL")
    void aNondeterministicColumnIsRefusedOnPostgresql(DatabaseLease lease) throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE SCHEMA collation_probe");
                //language=PostgreSQL
                statement.execute("SET LOCAL search_path TO collation_probe");
                //language=PostgreSQL
                statement.execute("CREATE COLLATION ignoring_case (provider = icu, locale = 'und-u-ks-level2', deterministic = false)");
                //language=PostgreSQL
                statement.execute("CREATE TABLE account (name VARCHAR(32) COLLATE ignoring_case)");

                DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(new SingleConnectionDataSource(connection, true)));

                assertEquals(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, refused.code());
                assertTrue(refused.getMessage().endsWith("account.name"), refused.getMessage());
            } finally {
                connection.rollback();
            }
        }
    }

    // TODO-CASE Oracle의 UTC 검사는 세션 시간대에 좌우되지 않음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.ORACLE, reason = "Oracle's driver gives a session the zone of the client")
    void theOracleClockDoesNotDependOnTheZoneOfTheSession(DatabaseLease lease) throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner()); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(true);
            //language=Oracle
            statement.execute("ALTER SESSION SET TIME_ZONE = '+09:00'");
            try {
                assertDoesNotThrow(() -> DatabaseClock.requireUtc(new SingleConnectionDataSource(connection, true), Clock.systemUTC()));
            } finally {
                //language=Oracle
                statement.execute("ALTER SESSION SET TIME_ZONE = '+00:00'");
            }
        }
    }
}
