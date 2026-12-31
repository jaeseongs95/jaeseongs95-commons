// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverPropertyInfo;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.crypto.LocalPrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** Boundary and behavior tests for {@link DataSourceFactory.PoolOptions}, {@code create(config, PoolOptions)}, and pool fill waiting. */
class DataSourceFactoryPoolOptionsTest {
    @TempDir
    Path tempDir;

    private static Driver h2RedirectDriver() {
        org.h2.Driver delegate = new org.h2.Driver();
        return new Driver() {
            @Override
            public Connection connect(String url, Properties info) throws SQLException {
                return delegate.connect("jdbc:h2:mem:pool_opts_test;DB_CLOSE_DELAY=-1", info);
            }

            @Override
            public boolean acceptsURL(String url) {
                return true;
            }

            @Override
            public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
                return new DriverPropertyInfo[0];
            }

            @Override
            public int getMajorVersion() {
                return 1;
            }

            @Override
            public int getMinorVersion() {
                return 0;
            }

            @Override
            public boolean jdbcCompliant() {
                return false;
            }

            @Override
            public Logger getParentLogger() {
                return Logger.getLogger(DataSourceFactoryPoolOptionsTest.class.getName());
            }
        };
    }

    @Test
    void poolOptionsValidatesRangesAndExposesExpectedDefaults() {
        DataSourceFactory.PoolOptions defaults = DataSourceFactory.PoolOptions.defaults();
        assertEquals(250L, defaults.validationTimeoutMillis());
        assertEquals(1_800_000L, defaults.maxLifetimeMillis());
        assertEquals(120_000L, defaults.keepaliveTimeMillis());
        assertEquals(DataSourceFactory.PoolOptions.FILL_TO_MAXIMUM, defaults.minimumIdle());
        assertTrue(defaults.emptyTextAsNull());
        assertTrue(defaults.verifyEncoding());

        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(249L, 1_000L, 0L, -1, true, true));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, -1L, 0L, -1, true, true));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, 0L, -1L, -1, true, true));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, 0L, 0L, -2, true, true));

        // Zero maxLifetime/keepalive and minimumIdle == 0 are allowed.
        DataSourceFactory.PoolOptions custom = new DataSourceFactory.PoolOptions(500L, 0L, 0L, 0, false, false);
        assertEquals(0L, custom.maxLifetimeMillis());
        assertEquals(0L, custom.keepaliveTimeMillis());
        assertEquals(0, custom.minimumIdle());
        assertFalse(custom.emptyTextAsNull());
        assertFalse(custom.verifyEncoding());
    }

    @Test
    void createAppliesCustomPoolOptionsIncludingMinimumIdleClampingAndWrapperToggle() throws Exception {
        Path pwFile = Files.writeString(tempDir.resolve("db.pw"), "secret\n");
        Driver h2Driver = h2RedirectDriver();
        try (JdbcDrivers drivers = new JdbcDrivers("pool-opts-test") {
            @Override
            public synchronized Driver find(Path location, String url) {
                return h2Driver;
            }
        }) {
            DataSourceFactory factory = new DataSourceFactory(
                    drivers,
                    Isolation.DEFAULT,
                    new LocalPrivateStorage(".probe-"),
                    new DataSourceFactory.PoolSettings("opts-pool", Duration.ofSeconds(2), Duration.ofSeconds(2)));
            DatabaseConnectionConfig config = new DatabaseConnectionConfig(
                    "jdbc:postgresql://127.0.0.1:55450/commons_test",
                    "sa",
                    pwFile,
                    tempDir,
                    DatabaseConnectionConfig.TlsPolicy.LOOPBACK_PLAINTEXT,
                    2,
                    Set.of());

            DataSourceFactory.PoolOptions unwrapped = new DataSourceFactory.PoolOptions(500L, 60_000L, 30_000L, 10, false, false);
            try (HikariDataSource ds = factory.create(config, unwrapped)) {
                assertEquals(500L, ds.getValidationTimeout());
                assertEquals(60_000L, ds.getMaxLifetime());
                assertEquals(30_000L, ds.getKeepaliveTime());
                // minimumIdle above poolSize (10 > 2) is clamped to poolSize (2).
                assertEquals(2, ds.getMinimumIdle());
                assertFalse(ds.getDataSource() instanceof EmptyTextAsNullDataSource);
                try (Connection c = ds.getConnection();
                     PreparedStatement ps = c.prepareStatement("SELECT ?")) {
                    ps.setString(1, "");
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals("", rs.getString(1));
                    }
                }
            }

            DataSourceFactory.PoolOptions wrapped = new DataSourceFactory.PoolOptions(300L, 120_000L, 0L, 1, true, true);
            try (HikariDataSource ds = factory.create(config, wrapped)) {
                assertEquals(300L, ds.getValidationTimeout());
                assertEquals(1, ds.getMinimumIdle());
                assertInstanceOf(EmptyTextAsNullDataSource.class, ds.getDataSource());
                try (Connection c = ds.getConnection();
                     PreparedStatement ps = c.prepareStatement("SELECT ?")) {
                    ps.setString(1, "");
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertNull(rs.getString(1));
                    }
                }
            }

            assertThrows(NullPointerException.class, () -> factory.create(nullValue(), wrapped));
            assertThrows(NullPointerException.class, () -> factory.create(config, nullValue()));
        }
    }

    @Test
    void waitUntilFilledHandlesTimeoutAndRestoresInterruptFlag() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        DataSource slowSecondConnection = new AbstractDataSource() {
            private final org.h2.Driver driver = new org.h2.Driver();

            @Override
            public Connection getConnection() throws SQLException {
                return getConnection("sa", "");
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                int n = attempts.incrementAndGet();
                if (n > 1) {
                    throw new SQLException("Simulated unavailable second slot", "08001");
                }
                return driver.connect("jdbc:h2:mem:pool_wait_test;DB_CLOSE_DELAY=-1", new Properties());
            }
        };

        DataSourceFactory.PoolOptions options = new DataSourceFactory.PoolOptions(250L, 60_000L, 0L, 2, false, false);
        long start = System.nanoTime();
        try (HikariDataSource pool = DataSourceFactory.pool("wait-timeout", slowSecondConnection, 2, Isolation.DEFAULT, Duration.ofSeconds(1), 250L, false, options)) {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertTrue(elapsedMs >= 150L, "Expected waitUntilFilled to wait near budget, elapsed=" + elapsedMs);
            assertEquals(1, pool.getHikariPoolMXBean().getTotalConnections());
        }

        // Interrupted thread must preserve its interrupt status when exiting waitUntilFilled.
        attempts.set(0);
        AtomicBoolean interruptPreserved = new AtomicBoolean();
        Thread t = new Thread(() -> {
            Thread.currentThread().interrupt();
            try (HikariDataSource pool = DataSourceFactory.pool("wait-interrupt", slowSecondConnection, 2, Isolation.DEFAULT, Duration.ofSeconds(1), 2_000L, false, options)) {
                assertEquals(2, pool.getMaximumPoolSize());
                interruptPreserved.set(Thread.currentThread().isInterrupted());
            } catch (DatabaseException ex) {
                assertEquals(DatabaseFailure.STORE_UNREACHABLE, ex.code());
                interruptPreserved.set(Thread.currentThread().isInterrupted());
            }
        });
        t.start();
        t.join(5_000L);
        assertFalse(t.isAlive());
        assertTrue(interruptPreserved.get(), "waitUntilFilled must restore the thread interrupt flag");
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}
