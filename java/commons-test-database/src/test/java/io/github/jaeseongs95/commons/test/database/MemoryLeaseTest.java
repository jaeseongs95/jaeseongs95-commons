// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;

/** The leases of an H2 memory database, which need no server. */
@VeridgerKind("UNIT")
class MemoryLeaseTest {
    private static final String TABLE = LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE;
    private static final String INSERT = "INSERT INTO " + TABLE + " (id, amount) VALUES (1, 0)";
    private static final String WRITE = "UPDATE " + TABLE + " SET amount = amount + 1 WHERE id = 1";
    private static final String COUNT = "SELECT COUNT(*) FROM " + TABLE;
    private static final Duration LIMIT = Duration.ofSeconds(60);

    private static TestDatabases databases() {
        return new TestDatabases(new LeaseTestProfile(), new TestDatabaseSettings("jdbc:h2:mem:lease", "sa", null, null, Optional.empty(), Optional.empty()));
    }

    // TODO-CASE H2 임대는 각자의 DB이며 나란히 빌리고 application 계정과 복사는 거절
    @Test
    void everyLeaseIsADatabaseOfItsOwn() {
        try (TestDatabases databases = databases(); DatabaseLease first = databases.newDatabase(); DatabaseLease second = databases.newDatabase()) {
            TestSql.client(first.owner()).sql(INSERT).update();

            assertEquals(DatabaseProduct.H2, first.product());
            assertNotEquals(first.config().jdbcUrl(), second.config().jdbcUrl());
            assertEquals(1, TestSql.client(first.owner()).sql(COUNT).query(Integer.class).single());
            assertEquals(0, TestSql.client(second.owner()).sql(COUNT).query(Integer.class).single());
            assertTrue(assertThrows(IllegalStateException.class, first::application).getMessage().contains("application account"));
            assertThrows(IllegalStateException.class, () -> databases.copyOf(first).close());
        }
    }

    // TODO-CASE JVM 끝의 닫기는 한 임대의 닫기가 실패해도 남은 임대를 모두 돌려주고 첫 실패에 뒤의 것을 붙임
    @Test
    void closingTheDatabasesGivesEveryLeaseBackAlthoughOneFails() {
        List<String> ran = new ArrayList<>();
        IllegalStateException first = new IllegalStateException("first lease");
        IllegalStateException second = new IllegalStateException("second lease");
        TestDatabases databases = databases();
        Lease one = (Lease) databases.newDatabase();
        Lease other = (Lease) databases.newDatabase();
        HikariDataSource pool = other.newPool(1, List.of());
        one.closedAtTheEnd(() -> ran.add("first"));
        one.closedAtTheEnd(() -> {
            throw first;
        });
        other.closedAtTheEnd(() -> ran.add("second"));
        other.closedAtTheEnd(() -> {
            throw second;
        });

        IllegalStateException thrown = assertThrows(IllegalStateException.class, databases::close);

        assertSame(first, thrown);
        assertArrayEquals(new Throwable[] {second}, thrown.getSuppressed());
        assertEquals(List.of("first", "second"), ran);
        assertTrue(pool.isClosed());
        assertThrows(IllegalStateException.class, one::owner);
        assertThrows(IllegalStateException.class, other::owner);
        databases.close();
    }

    // TODO-CASE 닫은 H2 임대의 DB는 없어짐
    @Test
    void aClosedLeaseLeavesNothing() throws SQLException {
        try (TestDatabases databases = databases()) {
            DatabaseLease lease = databases.newDatabase();
            String url = lease.config().jdbcUrl();
            TestSql.client(lease.owner()).sql(INSERT).update();
            lease.close();

            try (Connection connection = new org.h2.Driver().connect(url, credentials()); var tables = connection.getMetaData().getTables(null, null, "%LEASE%", null)) {
                assertFalse(tables.next());
            }
        }
    }

    private static java.util.Properties credentials() {
        java.util.Properties properties = new java.util.Properties();
        properties.setProperty("user", "sa");
        properties.setProperty("password", "");
        return properties;
    }

    // TODO-CASE H2에서도 잡은 트랜잭션 뒤의 대기를 데이터베이스에서 확인
    @Test
    void aWaitForAHeldTransactionIsSeen() throws Exception {
        try (TestDatabases databases = databases(); DatabaseLease lease = databases.newDatabase()) {
            TestSql.client(lease.owner()).sql(INSERT).update();
            try (HeldTransaction holder = HeldTransaction.on(lease.owner())) {
                holder.sql(WRITE).update();

                Future<Integer> behind = holder.startBehind(lease.lockWaits(), LIMIT, () -> TestSql.client(lease.owner()).sql(WRITE).update());

                holder.commit();
                assertEquals(1, behind.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            }
        }
    }

    // TODO-CASE dataSources(SERIALIZABLE)의 풀은 그 격리 수준
    @Test
    void theIsolationOfTheDataSourcesIsTheOneAskedFor() throws SQLException {
        try (TestDatabases databases = databases(); DatabaseLease lease = databases.newDatabase();
                HikariDataSource pool = lease.dataSources(Isolation.SERIALIZABLE).create(lease.config(1), DataSourceFactory.PoolOptions.defaults());
                Connection connection = pool.getConnection()) {
            assertEquals(Connection.TRANSACTION_SERIALIZABLE, connection.getTransactionIsolation());
        }
    }

    // TODO-CASE H2 URL에는 임대마다 이름 접미사와 DB_CLOSE_DELAY, LOCK_TIMEOUT을 붙이되 이미 준 값은 지킴
    @Test
    void theUrlOfALeaseKeepsTheSettingsGiven() {
        assertEquals("jdbc:h2:mem:app_x;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=60000", MemoryDatabases.ownUrl("jdbc:h2:mem:app", "x"));
        assertEquals("jdbc:h2:mem:app_x;lock_timeout=5;DB_CLOSE_DELAY=-1", MemoryDatabases.ownUrl("jdbc:h2:mem:app;lock_timeout=5", "x"));
    }
}
