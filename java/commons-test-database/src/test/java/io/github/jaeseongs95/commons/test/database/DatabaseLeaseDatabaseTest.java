// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseException;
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

    @Test
    @VeridgerCase("CF-TC-INT-0027")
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

    @Test
    @VeridgerCase("CF-TC-INT-0028")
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

    @Test
    @VeridgerCase("CF-TC-INT-0029")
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

    @Test
    @VeridgerCase("CF-TC-INT-0030")
    void anEmptyDatabaseHasNoTableOfTheProduct() throws SQLException {
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), TestDatabaseSettings.from(new LeaseTestProfile()));
                DatabaseLease lease = databases.newEmptyDatabase()) {
            assertFalse(hasTable(lease, LeaseTestProfile.FIRST_TABLE));
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0031")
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

    @Test
    @VeridgerCase("CF-TC-INT-0032")
    void theApplicationPoolIsRefusedWithoutAnAccount() {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        TestDatabaseSettings ownerOnly = new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), Optional.empty(), Optional.empty());
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), ownerOnly); DatabaseLease lease = databases.newDatabase()) {
            assertThrows(IllegalStateException.class, lease::application);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0033")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aCopyIsNotOpenToEveryAccount(DatabaseLease lease) {
        assertEquals(0, TestSql.client(lease.owner()).sql("SELECT COUNT(*) FROM pg_database d, aclexplode(COALESCE(d.datacl, acldefault('d', d.datdba))) a"
                + " WHERE d.datname = current_database() AND a.grantee = 0 AND a.privilege_type = 'CONNECT'").query(Integer.class).single());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0034")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void anUnknownApplicationAccountFailsTheLeaseAndLeavesNoDatabase(DatabaseLease probe) throws SQLException {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        TestDatabaseSettings unknown = new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), Optional.of("no_such_test_account"),
                Optional.of(Objects.requireNonNull(named.passwordFile(), "password file")));
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), unknown)) {
            String message = assertThrows(IllegalStateException.class, databases::newDatabase).getMessage();

            assertTrue(message.contains("no_such_test_account"), message);
            java.util.regex.Matcher database = java.util.regex.Pattern.compile("the test database (\\w+_c[0-9a-f]{16})").matcher(message);
            assertTrue(database.find(), message);
            try (Connection connection = TestSql.connect(probe.owner()); Statement statement = connection.createStatement();
                    ResultSet found = statement.executeQuery("SELECT 1 FROM pg_database WHERE datname = '" + database.group(1) + "'")) {
                assertFalse(found.next());
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0035")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "the statements are PostgreSQL session settings")
    void initialStatementsAreRunOnNewConnections(DatabaseLease lease) throws SQLException {
        try (HikariDataSource pool = lease.newPool(1, List.of("SET TIME ZONE 'Asia/Seoul'"))) {
            assertEquals("Asia/Seoul", TestSql.client(pool).sql("SHOW TimeZone").query(String.class).single());
        }
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> lease.newPool(1, List.of("SELECT no_such_column")).close());
        assertInstanceOf(DatabaseException.class, refused.getCause());
    }

    // TODO-CASE 사본에는 application 계정이 접속함
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "the application account of the test server is made there")
    void theApplicationAccountConnectsToACopy(DatabaseLease lease) {
        String account = TestDatabaseSettings.from(new LeaseTestProfile()).applicationUser().orElseThrow();

        assertEquals(account, TestSql.client(lease.application()).sql("SELECT current_user").query(String.class).single());
    }

    // TODO-CASE 프로필의 드라이버 속성은 임대의 풀과 풀 밖 연결에 전해짐
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "the driver property and the statement are PostgreSQL's")
    void theDriverPropertiesOfTheProfileReachEveryConnection() throws SQLException {
        LeaseTestProfile profile = new LeaseTestProfile(Map.of("ApplicationName", "commons-driver-property"));
        try (TestDatabases databases = new TestDatabases(profile, TestDatabaseSettings.from(profile)); DatabaseLease lease = databases.newDatabase()) {
            assertEquals("commons-driver-property", TestSql.client(lease.owner()).sql("SHOW application_name").query(String.class).single());
            try (Connection direct = lease.dataSources().direct(lease.config(1)).getConnection(); Statement statement = direct.createStatement();
                    ResultSet shown = statement.executeQuery("SHOW application_name")) {
                assertTrue(shown.next());
                assertEquals("commons-driver-property", shown.getString(1));
            }
        }
    }
}
