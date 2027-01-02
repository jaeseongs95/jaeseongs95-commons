// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;

/** What a lease gives a test: a database of its own with the product's pool, and what closing it leaves. */
@DatabaseTest
@VeridgerKind("INT")
class DatabaseLeaseDatabaseTest {
    private static final String FIRST = LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE;
    private static final String COUNT = "SELECT COUNT(*) FROM " + FIRST;
    private static final String INSERT = "INSERT INTO " + FIRST + " (id, amount) VALUES (1, 0)";

    private static int count(DataSource dataSource) {
        return TestSql.client(dataSource).sql(COUNT).query(Integer.class).single();
    }

    private static boolean hasTable(DatabaseLease lease, String table) throws SQLException {
        try (Connection connection = TestSql.connect(lease.owner())) {
            return new SchemaMetadata(connection, LeaseTestProfile.SCHEMA).hasTable(table);
        }
    }

    // TODO-CASE a leased database holds every migration and its pool commits nothing by itself, as the product's
    @Test
    void aLeaseIsMigratedAndAWriteWithoutACommitIsLost(DatabaseLease lease) throws SQLException {
        assertTrue(hasTable(lease, LeaseTestProfile.FIRST_TABLE));
        assertTrue(hasTable(lease, LeaseTestProfile.SECOND_TABLE));
        try (Connection connection = lease.owner().getConnection(); Statement statement = connection.createStatement()) {
            assertFalse(connection.getAutoCommit());
            statement.executeUpdate(INSERT);
        }
        assertEquals(0, count(lease.owner()));
        TestSql.client(lease.owner()).sql(INSERT).update();
        assertEquals(1, count(lease.owner()));
    }

    // TODO-CASE what one lease writes no other lease sees
    @Test
    void twoLeasesDoNotSeeEachOther() {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()))) {
            DatabaseLease first = databases.newDatabase();
            TestSql.client(first.owner()).sql(INSERT).update();
            if (first.product() != DatabaseProduct.POSTGRESQL) {
                first.close(); // one database, leased to one test at a time
            }
            try (DatabaseLease second = databases.newDatabase()) {
                assertEquals(0, count(second.owner()));
            }
            first.close();
        }
    }

    // TODO-CASE closing a lease closes its pools and gives the database back once; a closed lease refuses to be used
    @Test
    void aClosedLeaseIsRefusedAndClosingTwiceDoesNothing() {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()))) {
            DatabaseLease lease = databases.newDatabase();
            HikariDataSource pool = lease.newPool(1, List.of());
            lease.close();

            assertDoesNotThrow(lease::close);
            assertTrue(pool.isClosed());
            assertTrue(assertThrows(IllegalStateException.class, lease::owner).getMessage().contains("closed"));
        }
    }

    // TODO-CASE an empty database has no table of the product
    @Test
    void anEmptyDatabaseHasNoTableOfTheProduct() throws SQLException {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()));
                DatabaseLease lease = databases.newEmptyDatabase()) {
            assertFalse(hasTable(lease, LeaseTestProfile.FIRST_TABLE));
        }
    }

    // TODO-CASE a database up to a version holds the migrations up to it; a version that is not below the newest is refused
    @Test
    void aDatabaseAtAVersionHoldsTheMigrationsUpToIt() throws SQLException {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()))) {
            for (int refused : new int[] {0, 2, 3}) {
                assertThrows(IllegalArgumentException.class, () -> databases.newDatabaseAt(refused));
            }
            try (DatabaseLease lease = databases.newDatabaseAt(1)) {
                assertTrue(hasTable(lease, LeaseTestProfile.FIRST_TABLE));
                assertFalse(hasTable(lease, LeaseTestProfile.SECOND_TABLE));
            }
        }
    }

    // TODO-CASE without an application account the application's pool is refused, never replaced by the owner's
    @Test
    void theApplicationPoolIsRefusedWithoutAnAccount() {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        TestDatabaseSettings ownerOnly = new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), Optional.empty(), Optional.empty());
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), ownerOnly); DatabaseLease lease = databases.newDatabase()) {
            assertThrows(IllegalStateException.class, lease::application);
        }
    }

    // TODO-CASE a copied database lets no account connect that was not granted to
    @Test
    void aCopyIsNotOpenToEveryAccount(DatabaseLease lease) {
        if (lease.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
        assertEquals(0, TestSql.client(lease.owner()).sql("SELECT COUNT(*) FROM pg_database d, aclexplode(COALESCE(d.datacl, acldefault('d', d.datdba))) a"
                + " WHERE d.datname = current_database() AND a.grantee = 0 AND a.privilege_type = 'CONNECT'").query(Integer.class).single());
    }

    // TODO-CASE an application account that cannot be granted the database fails the lease by its name and leaves no database
    @Test
    void anUnknownApplicationAccountFailsTheLeaseAndLeavesNoDatabase(DatabaseLease probe) throws SQLException {
        if (probe.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        TestDatabaseSettings unknown = new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), Optional.of("no_such_test_account"),
                Optional.of(named.passwordFile()));
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), unknown)) {
            String message = assertThrows(IllegalStateException.class, databases::newDatabase).getMessage();

            assertTrue(message.contains("no_such_test_account"), message);
            java.util.regex.Matcher database = java.util.regex.Pattern.compile("the test database (\\w+)").matcher(message);
            assertTrue(database.find(), message);
            try (Connection connection = TestSql.connect(probe.owner()); Statement statement = connection.createStatement();
                    ResultSet found = statement.executeQuery("SELECT 1 FROM pg_database WHERE datname = '" + database.group(1) + "'")) {
                assertFalse(found.next());
            }
        }
    }

    // TODO-CASE the statements for new connections are in force on every connection of a pool, and one that fails fails the borrow
    @Test
    void initialStatementsAreRunOnNewConnections(DatabaseLease lease) throws SQLException {
        if (lease.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
        try (HikariDataSource pool = lease.newPool(1, List.of("SET TIME ZONE 'Asia/Seoul'"))) {
            assertEquals("Asia/Seoul", TestSql.client(pool).sql("SHOW TimeZone").query(String.class).single());
        }
        assertThrows(Exception.class, () -> {
            try (HikariDataSource pool = lease.newPool(1, List.of("SELECT no_such_column")); Connection connection = pool.getConnection()) {
                connection.getAutoCommit();
            }
        });
    }
}
