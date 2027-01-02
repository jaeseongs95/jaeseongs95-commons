// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.Pools;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * A test that drops the schemas under a pool replaces the pool's connections ({@link Pools#renewConnections}), and the next test's first borrow must not wait for a
 * connection to be opened: a borrower waits one second ({@code connectionTimeout}), which is for a connection another call gives back. A test whose own body never used the
 * database was followed by a borrow that found the pool empty and timed out while the new connections were still being opened.
 *
 * <p>Here opening a connection takes longer than that second, so a borrow that has to wait for an opening fails every time; nothing else is timed.
 */
@DatabaseTest
@VeridgerKind("INT")
class SchemaDropRefillsThePoolTest {
    private static final Duration BORROW_WAIT = Duration.ofSeconds(1);
    private static final Duration FIRST_CONNECTION = Duration.ofSeconds(10);
    /** Longer than a borrower's wait of 1 s ({@code connectionTimeout}). */
    private static final Duration OPENING = Duration.ofMillis(1_200);

    /** Connections of the lease's pool, each handed out {@link #OPENING} after it was asked for, counted in {@code opened}. */
    private static DataSource slowToOpen(DataSource owner, AtomicInteger opened) {
        return new DelegatingDataSource(owner) {
            @Override
            @NullMarked
            public Connection getConnection() throws SQLException {
                try {
                    Thread.sleep(OPENING);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while a connection was opened", interrupted);
                }
                opened.incrementAndGet();
                return super.getConnection();
            }
        };
    }

    @Test
    @VeridgerCase("CF-TC-INT-0116")
    void theFirstBorrowAfterTheConnectionsAreReplacedIsLentAtOnce(DatabaseLease lease) throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (HikariDataSource pool = DataSourceFactory.pool("renewed", slowToOpen(lease.owner(), opened), 1, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(), lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults())) {
            Pools.renewConnections(pool);
            try (Connection first = pool.getConnection()) {
                assertTrue(first.isValid(5));
            }
            assertEquals(2, opened.get(), "the connection of the pool was replaced by a new one");
        }
    }
}
