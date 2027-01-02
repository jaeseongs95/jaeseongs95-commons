// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.Awaiting;

/** What a lease holds of the limits of the server and gives back, how closing meets the making of a lease, and copies of a filled database. */
@DatabaseTest
@EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "a database of its own is made and copied on PostgreSQL only")
@VeridgerKind("INT")
class LeaseLifetimeDatabaseTest {
    private static final String FIRST = LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE;
    private static final String COUNT = "SELECT COUNT(*) FROM " + FIRST;
    private static final String FIRST_ROW = "INSERT INTO " + FIRST + " (id, amount) VALUES (1, 0)";
    private static final String SECOND_ROW = "INSERT INTO " + FIRST + " (id, amount) VALUES (2, 0)";
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(60);
    /** The connections of one lease of the profile without an application account: three beside the pools and the owner pool. */
    private static final int ONE_LEASE = 3 + new LeaseTestProfile().poolSize();

    private static TestDatabaseSettings ownerOnly(TestDatabaseSettings named) {
        return new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), Optional.empty(), Optional.empty());
    }

    private static int count(DataSource dataSource) {
        return TestSql.client(dataSource).sql(COUNT).query(Integer.class).single();
    }

    @Test
    // TODO-CASE A test that waits for the exclusive database holds no connections, so the test that has it can still open a pool under a tight limit; that database is not copied.
    void aTestThatWaitsForTheExclusiveDatabaseHoldsNoConnections(DatabaseLease probe) throws Exception {
        try (PostgresClonesDatabaseTest.Base base = new PostgresClonesDatabaseTest.Base(probe);
                ExecutorService other = Executors.newSingleThreadExecutor();
                TestDatabases databases = new TestDatabases(new LeaseTestProfile(), ownerOnly(base.settings), false,
                        new ConnectionLimits(ONE_LEASE + 2, Integer.MAX_VALUE, Integer.MAX_VALUE))) {
            DatabaseLease first = databases.newDatabase();
            assertThrows(IllegalStateException.class, () -> databases.copyOf(first));
            Future<?> second = other.submit(() -> databases.newDatabase().close());
            Awaiting.until(() -> databases.waitingForTheDatabase() == 1, LIMIT, "the second test waiting for the database");

            try (HikariDataSource pool = first.newPool(2, List.of())) {
                assertEquals(0, count(pool));
            }
            first.close();

            second.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        }
    }

    @Test
    // TODO-CASE Closing the test databases waits for a lease that is being made, closes it and refuses it, also when it waits for what an open lease holds.
    void aLeaseThatIsMadeWhileTheDatabasesCloseIsClosedAndRefused(DatabaseLease probe) throws Exception {
        try (PostgresClonesDatabaseTest.Base base = new PostgresClonesDatabaseTest.Base(probe);
                ExecutorService other = Executors.newSingleThreadExecutor();
                TestDatabases databases = new TestDatabases(new LeaseTestProfile(), base.settings, false, null)) {
            DatabaseLease first = databases.newDatabase();
            Future<DatabaseLease> second = other.submit(databases::newDatabase);
            Awaiting.until(() -> databases.waitingForTheDatabase() == 1, LIMIT, "the second test waiting for the database");

            Runnable closing = databases::close;
            closing.run();

            ExecutionException refused = assertThrows(ExecutionException.class, () -> second.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class, refused.getCause());
            assertTrue(refused.getCause().getMessage().contains("closed"), refused.getCause().getMessage());
            assertThrows(IllegalStateException.class, first::owner);
        }
    }

    @Test
    // TODO-CASE A pool of a lease gives its connections back when it is closed, and a pool that could not be opened keeps none.
    void aClosedOrFailedPoolGivesItsConnectionsBack() {
        TestDatabaseSettings named = ownerOnly(TestDatabaseSettings.from(new LeaseTestProfile()));
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), named, true, new ConnectionLimits(ONE_LEASE + 2, Integer.MAX_VALUE, Integer.MAX_VALUE));
                DatabaseLease lease = databases.newDatabase()) {
            lease.newPool(2, List.of()).close();
            assertThrows(IllegalStateException.class, () -> lease.newPool(2, List.of("SELECT no_such_column")).close());

            try (HikariDataSource pool = lease.newPool(2, List.of())) {
                assertEquals(0, count(pool));
            }
        }
    }

    @Test
    // TODO-CASE The connection limit of a database binds the leases that are on it and not the leases on copies of it.
    void theLimitOfTheConfiguredDatabaseBindsOnlyTheExclusiveLease(DatabaseLease probe) throws SQLException {
        try (PostgresClonesDatabaseTest.Base base = new PostgresClonesDatabaseTest.Base(probe)) {
            base.limitToFiveConnections();
            try (TestDatabases copies = new TestDatabases(new LeaseTestProfile(), ownerOnly(base.settings))) {
                copies.newDatabase().close();
            }
            try (TestDatabases exclusive = new TestDatabases(new LeaseTestProfile(), ownerOnly(base.settings), false, null)) {
                String message = assertThrows(IllegalStateException.class, exclusive::newDatabase).getMessage();

                assertTrue(message.contains("the database ") && message.contains("limit is 3"), message);
            }
        }
    }

    @Test
    // TODO-CASE A lease that cannot connect says the account, the database and the settings that name them, and neither the URL nor the password.
    void aRefusedConnectionNamesTheAccountTheDatabaseAndTheSettings(@TempDir Path folder) throws IOException {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        Path wrong = Files.writeString(folder.resolve("password"), "not-the-password\n");
        TestDatabaseSettings refused = new TestDatabaseSettings(named.url(), named.user(), wrong, named.driverPath(), named.applicationUser(), named.applicationPasswordFile());
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), refused)) {
            String message = assertThrows(IllegalStateException.class, databases::newDatabase).getMessage();

            for (String part : List.of("account " + named.user(), "commons.test.database.user", "commons.test.database.url", named.baseDatabase().orElseThrow())) {
                assertTrue(message.contains(part), message);
            }
            assertFalse(message.contains("jdbc:") || message.contains("not-the-password"), message);
        }
    }

    @Test
    // TODO-CASE An application account that cannot log in is named with the property that names it.
    void aRefusedApplicationAccountIsNamed(@TempDir Path folder) throws IOException {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        Path wrong = Files.writeString(folder.resolve("password"), "not-the-password\n");
        TestDatabaseSettings refused = new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), named.applicationUser(), Optional.of(wrong));
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), refused); DatabaseLease lease = databases.newDatabase()) {
            String message = assertThrows(IllegalStateException.class, lease::application).getMessage();

            assertTrue(message.contains("account " + named.applicationUser().orElseThrow() + " (commons.test.database.applicationUser)"), message);
            assertFalse(message.contains("jdbc:") || message.contains("not-the-password"), message);
        }
    }

    @Test
    // TODO-CASE A copy of a filled database holds its rows, and what a copy writes is in neither the source nor another copy.
    void aCopyHoldsTheRowsOfItsSourceAndItsWritesStayInIt() {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()));
                DatabaseLease source = databases.newDatabase()) {
            try (HikariDataSource filling = source.newPool(1, List.of())) {
                TestSql.client(filling).sql(FIRST_ROW).update();
            }
            try (DatabaseLease first = databases.copyOf(source); DatabaseLease second = databases.copyOf(source)) {
                assertEquals(1, count(first.owner()));
                TestSql.client(first.owner()).sql(SECOND_ROW).update();

                assertEquals(1, count(second.owner()));
                assertEquals(1, count(source.owner()));
            }
        }
    }

    @Test
    // TODO-CASE A database with an open pool is not copied.
    void aSourceWithAnOpenPoolIsNotCopied() {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()));
                DatabaseLease source = databases.newDatabase()) {
            try (HikariDataSource _ = source.newPool(1, List.of())) {
                assertTrue(assertThrows(IllegalStateException.class, () -> databases.copyOf(source)).getMessage().contains("open pool"));
            }
            source.owner();

            assertTrue(assertThrows(IllegalStateException.class, () -> databases.copyOf(source)).getMessage().contains("open pool"));
        }
    }

    @Test
    // TODO-CASE 풀을 쓴 임대는 closePools 뒤에 복사되고, 그 뒤에 부른 풀과 관찰 연결은 새로 열림
    void aSourceWhosePoolsWereClosedIsCopiedAndOpensThemAgain() {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()))) {
            // Closed by the test; the databases close it after a failure.
            DatabaseLease source = databases.newDatabase();
            DataSource before = source.owner();
            TestSql.client(before).sql(FIRST_ROW).update();
            source.application();
            LockWaits observed = source.lockWaits();
            HikariDataSource own = source.newPool(1, List.of());
            assertThrows(IllegalStateException.class, () -> databases.copyOf(source));

            source.closePools();

            assertTrue(own.isClosed());
            try (DatabaseLease copy = databases.copyOf(source)) {
                assertEquals(1, count(copy.owner()));
            }
            assertNotSame(before, source.owner());
            assertEquals(1, count(source.owner()));
            assertNotSame(observed, source.lockWaits());
            source.close();
            assertThrows(IllegalStateException.class, source::closePools);
        }
    }

    @Test
    // TODO-CASE closePools는 newPool이 예약한 연결을 돌려줌
    void closingThePoolsGivesTheConnectionsOfNewPoolsBack() {
        TestDatabaseSettings named = ownerOnly(TestDatabaseSettings.from(new LeaseTestProfile()));
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), named, true, new ConnectionLimits(ONE_LEASE + 2, Integer.MAX_VALUE, Integer.MAX_VALUE));
                DatabaseLease lease = databases.newDatabase()) {
            lease.newPool(2, List.of());

            lease.closePools();

            // Without the two connections of the first pool this waits for them and fails.
            try (HikariDataSource again = lease.newPool(2, List.of())) {
                assertEquals(0, count(again));
            }
        }
    }
}
