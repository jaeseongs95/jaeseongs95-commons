// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;

/** The leases that are new databases, for a profile whose statements name no database. */
@VeridgerKind("UNIT")
class OwnDatabaseTest {
    // TODO-CASE URL의 DB 이름만 바꾸고 선택 사항은 그대로 두며 알 수 없는 형식은 바꾸지 않음
    @Test
    void onlyTheDatabaseOfTheUrlIsReplaced() {
        assertEquals(Optional.of("jdbc:mariadb://h:3306/x?sslMode=verify-full&ca=/p/a.pem"),
                OwnDatabases.withDatabase("jdbc:mariadb://h:3306/db?sslMode=verify-full&ca=/p/a.pem", "x"));
        assertEquals(Optional.of("jdbc:sqlserver://h:1433;encrypt=true;databaseName=x;user=u"),
                OwnDatabases.withDatabase("jdbc:sqlserver://h:1433;encrypt=true;databaseName=db;user=u", "x"));
        assertEquals(Optional.empty(), OwnDatabases.withDatabase("jdbc:oracle:thin:@//h:1521/db", "x"));
    }

    // TODO-CASE 새 DB를 만드는 프로필의 두 임대는 서로 다른 DB이고 닫은 뒤에는 없음
    @Test
    @Tag("database")
    @EnabledOnDatabase(value = {DatabaseProduct.MARIADB, DatabaseProduct.MYSQL, DatabaseProduct.SQLSERVER},
            reason = "a new database is leased on these; PostgreSQL copies, and Oracle and Db2 make none")
    void twoLeasesAreTwoDatabases() {
        try (TestDatabases databases = new TestDatabases(new Relocatable(), TestDatabaseSettings.from(new LeaseTestProfile()));
                DatabaseLease first = databases.newDatabase();
                DatabaseLease second = databases.newDatabase()) {
            TestSql.client(first.owner()).sql("INSERT INTO own_lease (id) VALUES (1)").update();

            assertNotEquals(first.config().jdbcUrl(), second.config().jdbcUrl());
            assertEquals(0, TestSql.client(second.owner()).sql("SELECT COUNT(*) FROM own_lease").query(Integer.class).single());
        }
    }

    private static final class Relocatable implements TestDatabaseProfile {
        @Override
        public String propertyPrefix() {
            return "commons.test.database";
        }

        @Override
        public String environmentPrefix() {
            return "COMMONS_TEST_DB";
        }

        @Override
        public String schema() {
            return LeaseTestProfile.SCHEMA;
        }

        @Override
        public boolean leasesNewDatabases() {
            return true;
        }

        @Override
        public JdbcDrivers newDrivers() {
            return new LeaseTestProfile().newDrivers();
        }

        @Override
        public DataSourceFactory dataSources(Isolation isolation) {
            return new DataSourceFactory(isolation, new DataSourceFactory.PoolSettings("commons-test", Duration.ofSeconds(10), Duration.ofSeconds(30)));
        }

        @Override
        public void migrate(ConfiguredDataSources dataSources, DatabaseConnectionConfig config) throws SQLException {
            try (Connection connection = dataSources.direct(config).getConnection(); Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE own_lease (id INTEGER NOT NULL)");
                if (!connection.getAutoCommit()) {
                    connection.commit();
                }
            }
        }
    }
}
