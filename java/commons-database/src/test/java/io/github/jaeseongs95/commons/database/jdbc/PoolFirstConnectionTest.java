// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.transaction.annotation.Isolation;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.database.DatabaseProduct;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.test.TestPrivateStorage;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * A new pool's first connection is opened when the pool is made, with a time of its own, and not inside its first borrower's wait (connectionTimeout, 1 s). Opening a connection
 * is made to take longer than that wait here, the way a busy machine makes it take: the first borrow must still get a connection at once.
 */
@VeridgerKind("INT")
@DatabaseTest
class PoolFirstConnectionTest {
    private static final Duration BORROW_WAIT = Duration.ofSeconds(1);
    private static final Duration FIRST_CONNECTION = Duration.ofSeconds(10);
    /** Longer than a borrower's wait of 1 s. */
    private static final Duration OPENING = Duration.ofMillis(1_500);

    /** The database of the run, where opening a connection takes {@link #OPENING} more. */
    private static DataSource slowToOpen(DatabaseLease lease, AtomicInteger opened) {
        DataSource direct = lease.dataSources().direct(lease.config(1));
        return new DelegatingDataSource(direct) {
            @Override
            @NullMarked
            public Connection getConnection() throws SQLException {
                try {
                    TimeUnit.MILLISECONDS.sleep(OPENING.toMillis());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while opening", "08001", interrupted);
                }
                opened.incrementAndGet();
                return super.getConnection();
            }
        };
    }

    /**
     * The pool the factory makes ({@link ConfiguredDataSources#create}) is the pool these cases check: every connection open before it is handed out, its first one with its own time
     * and not the borrow's. A create() that handed the pool another time, or none, would pass the cases that call pool() directly.
     */
    @Test
    @VeridgerCase("CF-TC-INT-0111")
    void theFactorysPoolIsOpenToItsSizeAndOpensItsFirstConnectionWithItsOwnTime(DatabaseLease lease) {
        try (JdbcDrivers drivers = new JdbcDrivers("test-jdbc-driver", DriverCopies.temporaryFiles())) {
            ConfiguredDataSources factory = new ConfiguredDataSources(drivers, new TestPrivateStorage(),
                    new DataSourceFactory(Isolation.READ_COMMITTED, new DataSourceFactory.PoolSettings("test-pool", BORROW_WAIT, FIRST_CONNECTION)));
            try (HikariDataSource pool = factory.create(lease.config(3), DataSourceFactory.PoolOptions.defaults())) {
                assertEquals(FIRST_CONNECTION.toMillis(), pool.getInitializationFailTimeout(), "the first connection's own time");
                assertEquals(3, pool.getMaximumPoolSize());
                assertEquals(pool.getMaximumPoolSize(), pool.getMinimumIdle(), "a fixed size: a borrow never waits for a connection to be opened");
                assertEquals(BORROW_WAIT.toMillis(), pool.getConnectionTimeout(), "a borrow waits the time the caller gave");
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0112")
    void theFirstBorrowOfANewPoolGetsAConnectionHoweverLongOpeningOneTakes(DatabaseLease lease) throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (HikariDataSource pool = DataSourceFactory.pool("first-connection", slowToOpen(lease, opened), 1, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(), lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults())) {
            int held = pool.getHikariPoolMXBean().getTotalConnections();
            try (Connection first = pool.getConnection()) {
                assertTrue(first.isValid(5));
            }
            assertEquals(1, held, "the pool held its first connection when it was handed out");
            assertEquals(1, opened.get(), "the borrow took the connection the pool had opened");
        }
    }

    /** The database of the run, where the first {@code lost} connections are closed by the time the pool sets them up, as the driver closes one whose answer comes too late. */
    private static DataSource losingTheFirst(DatabaseLease lease, int lost, AtomicInteger opened) {
        return new DelegatingDataSource(lease.dataSources().direct(lease.config(1))) {
            @Override
            @NullMarked
            public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection();
                if (opened.incrementAndGet() <= lost) {
                    connection.close();
                }
                return connection;
            }
        };
    }

    @Test
    @VeridgerCase("CF-TC-INT-0113")
    void aFirstConnectionThatIsLostWhileItIsSetUpIsOpenedAgain(DatabaseLease lease) throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (HikariDataSource pool = DataSourceFactory.pool("lost-once", losingTheFirst(lease, 1, opened), 1, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(), lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults());
                Connection borrowed = pool.getConnection()) {
            assertTrue(borrowed.isValid(5));
            assertEquals(2, opened.get(), "the lost connection and the one that took its place");
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0004")
    void aPoolWhoseConnectionsAreAlwaysLostIsUnreachableAfterAFewAttempts(DatabaseLease lease) {
        AtomicInteger opened = new AtomicInteger();
        DatabaseException failure = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.pool("always-lost", losingTheFirst(lease, Integer.MAX_VALUE, opened), 1, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(), lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults()).close());
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, failure.code(), failure.toString());
        assertEquals(3, opened.get(), "the attempts are bounded");
    }

    @Test
    @VeridgerCase("CF-TC-INT-0114")
    void aDatabaseThatCannotBeReachedWithinTheFirstConnectionsTimeIsUnreachable(DatabaseLease lease) {
        DataSource refusing = new DelegatingDataSource(lease.dataSources().direct(lease.config(1))) {
            @Override
            @NullMarked
            public Connection getConnection() throws SQLException {
                throw new SQLException("Connection refused", "08001");
            }
        };
        DatabaseException failure = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.pool("unreachable", refusing, 2, Isolation.READ_COMMITTED, BORROW_WAIT, 1_500, lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults()).close());
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, failure.code(), failure.toString());
    }

    @Test
    // TODO-CASE minimumIdle이 0인 새 풀은 연 첫 연결을 첫 대여에 씀
    void aPoolThatKeepsNoIdleConnectionLendsTheOneItWasOpenedWith(DatabaseLease lease) throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (HikariDataSource pool = DataSourceFactory.pool("no-idle", slowToOpen(lease, opened), 2, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(),
                lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults().withMinimumIdle(0))) {
            assertEquals(0, pool.getMinimumIdle());
            assertEquals(1, pool.getHikariPoolMXBean().getTotalConnections(), "the pool held its first connection when it was handed out");
            try (Connection first = pool.getConnection()) {
                assertTrue(first.isValid(5));
            }
            assertEquals(1, opened.get(), "the borrow took the connection the pool had opened");
        }
    }
}
