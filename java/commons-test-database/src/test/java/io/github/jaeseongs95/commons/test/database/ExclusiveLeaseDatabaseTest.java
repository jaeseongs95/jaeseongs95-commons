// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/** The exclusive lease across two users of one database, which stand for two JVMs: the second waits for the lock of the database until the first lease is closed. */
@DatabaseTest
@DisabledOnDatabase(value = DatabaseProduct.H2, reason = "every lease of an H2 memory database is a new database, so none waits for another")
@VeridgerKind("INT")
class ExclusiveLeaseDatabaseTest {
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(120);

    private static TestDatabases exclusive() {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        TestDatabaseSettings owner = new TestDatabaseSettings(named.url(), named.user(), named.passwordFile(), named.driverPath(), Optional.empty(), Optional.empty());
        return new TestDatabases(new LeaseTestProfile(), owner, false, null);
    }

    // TODO-CASE 한 DB의 두 배타 임대는 DB 잠금에서 기다리고 첫 임대를 닫으면 둘째가 이어짐
    @Test
    void theSecondLeaseOfTheDatabaseWaitsForTheFirst(DatabaseLease probe) throws SQLException, InterruptedException, java.util.concurrent.ExecutionException,
            java.util.concurrent.TimeoutException {
        // The probe is a lease of the shared databases and stays open beside these: it is a copy on PostgreSQL, and the same database elsewhere.
        probe.close();
        try (ExecutorService other = Executors.newSingleThreadExecutor(); TestDatabases first = exclusive(); TestDatabases second = exclusive()) {
            DatabaseLease held = first.newDatabase();
            Future<?> waiting = other.submit(() -> second.newDatabase().close());

            LockWaits.observing(held.owner()).awaitBlockedBy(first.holdingSession(), 1, LIMIT);
            assertFalse(waiting.isDone());
            held.close();

            waiting.get(LIMIT.toSeconds(), TimeUnit.SECONDS);
        }
    }

    // TODO-CASE CREATEDB 권한이 없는 PostgreSQL 계정은 설정한 DB를 배타 임대함
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only there does an account copy databases, or not")
    void anAccountThatMayNotMakeDatabasesLeasesTheConfiguredOne(DatabaseLease probe) throws SQLException, IOException {
        TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String account = "commons_plain_" + suffix;
        String database = "commons_plain_db_" + suffix;
        String password = Files.readAllLines(Objects.requireNonNull(named.passwordFile())).getFirst();
        try (Connection admin = TestSql.connect(probe.owner()); Statement statement = admin.createStatement()) {
            admin.setAutoCommit(true);
            try {
                statement.execute("CREATE ROLE " + account + " LOGIN PASSWORD '" + password.replace("'", "''") + "'");
                statement.execute("CREATE DATABASE " + database);
                statement.execute("GRANT CONNECT, CREATE ON DATABASE " + database + " TO " + account);
                TestDatabaseSettings plain = new TestDatabaseSettings(named.urlOf(database), account, named.passwordFile(), named.driverPath(), Optional.empty(),
                        Optional.empty());

                try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), plain); DatabaseLease lease = databases.newDatabase()) {
                    assertEquals(plain.url(), lease.config().jdbcUrl());
                    assertEquals(0, TestSql.client(lease.owner()).sql("SELECT COUNT(*) FROM commons_test.lease_v1").query(Integer.class).single());
                    assertTrue(databases.holdingSession() > 0, "the lease holds the lock of the configured database");
                }
            } finally {
                statement.execute("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
                statement.execute("DROP ROLE IF EXISTS " + account);
            }
        }
    }
}
