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

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.database.TestDatabase;

/**
 * The fixture that drops the schemas replaces the pool's connections ({@link TestDatabase#renewConnections}), and the next test's first borrow must not wait for a
 * connection to be opened: a borrower waits one second ({@code connectionTimeout}), which is for a connection another call gives back. A test whose own body never used the
 * database was followed by a borrow that found the pool empty and timed out while the new connections were still being opened.
 *
 * <p>Here opening a connection takes longer than that second, so a borrow that has to wait for an opening fails every time; nothing else is timed.
 */
@DatabaseTest
class SchemaDropRefillsThePoolTest {
    private static final Duration BORROW_WAIT = Duration.ofSeconds(1);
    private static final Duration FIRST_CONNECTION = Duration.ofSeconds(10);
    /** Longer than a borrower's wait of 1 s ({@code connectionTimeout}). */
    private static final Duration OPENING = Duration.ofMillis(1_200);

    /** Connections of the test JVM's one pool, each handed out {@link #OPENING} after it was asked for, counted in {@code opened}. */
    private static DataSource slowToOpen(AtomicInteger opened) {
        return new DelegatingDataSource(TestDatabase.pool()) {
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
    void theFirstBorrowAfterTheConnectionsAreReplacedIsLentAtOnce() throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (HikariDataSource pool = DataSourceFactory.pool("renewed", slowToOpen(opened), 1, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(), TestDatabase.product() == DatabaseProduct.ORACLE)) {
            TestDatabase.renewConnections(pool);
            try (Connection first = pool.getConnection()) {
                assertTrue(first.isValid(5));
            }
            assertEquals(2, opened.get(), "the connection of the pool was replaced by a new one");
        }
    }
}
