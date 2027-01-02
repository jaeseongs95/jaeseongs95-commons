// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.logging.Logger;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.TestPrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** Boundary and behavior tests for {@link DataSourceFactory.PoolOptions}, {@code create(..., PoolOptions)}, and pool fill waiting. */
@VeridgerKind("UNIT")
class DataSourceFactoryPoolOptionsTest {
    @TempDir
    Path tempDir;

    private static Driver h2RedirectDriver(AtomicBoolean reportNonUtf8, String dbName) {
        org.h2.Driver delegate = new org.h2.Driver();
        return new Driver() {
            @Override
            public Connection connect(String url, Properties info) throws SQLException {
                return disguised(delegate.connect("jdbc:h2:mem:" + dbName, info), reportNonUtf8);
            }

            /** The connection behind a proxy that answers as a database with another encoding while {@code reportNonUtf8} is set; closing the proxy closes it. */
            private Connection disguised(Connection real, AtomicBoolean reportNonUtf8) {
                return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                        Connection.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        (_, method, args) -> {
                            if ("prepareStatement".equals(method.getName()) && reportNonUtf8.get()
                                    && args != null && args.length >= 1 && args[0] instanceof String sql
                                    && sql.toLowerCase(java.util.Locale.ROOT).contains("char_length")) {
                                PreparedStatement raw = (PreparedStatement) method.invoke(real, args);
                                return java.lang.reflect.Proxy.newProxyInstance(
                                        PreparedStatement.class.getClassLoader(),
                                        new Class<?>[] {PreparedStatement.class},
                                        (_, sm, sargs) -> "executeQuery".equals(sm.getName()) ? singleProbeResultSet() : unwrapInvoke(sm, raw, sargs));
                            }
                            if ("getMetaData".equals(method.getName()) && reportNonUtf8.get()) {
                                java.sql.DatabaseMetaData meta = (java.sql.DatabaseMetaData) method.invoke(real, args);
                                return java.lang.reflect.Proxy.newProxyInstance(
                                        java.sql.DatabaseMetaData.class.getClassLoader(),
                                        new Class<?>[] {java.sql.DatabaseMetaData.class},
                                        (_, mm, margs) -> "getDatabaseProductName".equals(mm.getName()) ? "PostgreSQL" : unwrapInvoke(mm, meta, margs));
                            }
                            return unwrapInvoke(method, real, args);
                        });
            }

            private static Object unwrapInvoke(java.lang.reflect.Method method, Object target, Object @Nullable [] args) throws Throwable {
                try {
                    return method.invoke(target, args);
                } catch (java.lang.reflect.InvocationTargetException ex) {
                    throw ex.getCause() != null ? ex.getCause() : ex;
                }
            }

            private ResultSet singleProbeResultSet() {
                AtomicBoolean beforeFirst = new AtomicBoolean(true);
                return (ResultSet) java.lang.reflect.Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (_, rm, _) -> switch (rm.getName()) {
                            case "next" -> beforeFirst.getAndSet(false);
                            case "getInt" -> 10;
                            case "getString" -> "한글?";
                            case "wasNull" -> false;
                            case "close" -> null;
                            case "isClosed" -> !beforeFirst.get();
                            default -> throw new UnsupportedOperationException(rm.getName());
                        });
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
    @VeridgerCase("CF-TC-UNIT-0818")
    void poolOptionsValidatesRangesAndExposesExpectedDefaults() {
        DataSourceFactory.PoolOptions defaults = DataSourceFactory.PoolOptions.defaults();
        assertEquals(250L, defaults.validationTimeoutMillis());
        assertEquals(1_800_000L, defaults.maxLifetimeMillis());
        assertEquals(120_000L, defaults.keepaliveTimeMillis());
        assertEquals(DataSourceFactory.PoolOptions.FILL_TO_MAXIMUM, defaults.minimumIdle());
        // Oracle alone by default: the factory wraps its connections whatever this says.
        assertFalse(defaults.emptyTextAsNull());
        assertFalse(defaults.autoCommit());
        assertEquals(600_000L, defaults.idleTimeoutMillis());
        assertEquals(EnumSet.allOf(StartupCheck.class), defaults.checks());

        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(249L, 1_000L, 0L, -1, true, Set.of(StartupCheck.ENCODING), 0L, false, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, -1L, 0L, -1, true, Set.of(StartupCheck.ENCODING), 0L, false, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, 0L, -1L, -1, true, Set.of(StartupCheck.ENCODING), 0L, false, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, 0L, 0L, -2, true, Set.of(StartupCheck.ENCODING), 0L, false, 0, List.of()));

        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, 0L, 0L, -1, false, Set.of(), 9_999L, false, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DataSourceFactory.PoolOptions(250L, 0L, 0L, -1, false, Set.of(), 0L, false, -1, List.of()));

        // Zero maxLifetime/keepalive and minimumIdle == 0 are allowed.
        DataSourceFactory.PoolOptions custom = new DataSourceFactory.PoolOptions(500L, 0L, 0L, 0, false, Set.of(), 0L, false, 0, List.of());
        assertEquals(0L, custom.maxLifetimeMillis());
        assertEquals(0L, custom.keepaliveTimeMillis());
        assertEquals(0, custom.minimumIdle());
        assertFalse(custom.emptyTextAsNull());
        assertFalse(custom.checks().contains(StartupCheck.ENCODING));
    }

    // TODO-CASE a keepalive interval is off or at least 30 seconds, so that the pool never silently turns it off
    @Test
    void aKeepaliveShorterThanThePoolTakesIsRefused() {
        DataSourceFactory.PoolOptions defaults = DataSourceFactory.PoolOptions.defaults();

        assertThrows(IllegalArgumentException.class, () -> defaults.withKeepaliveTimeMillis(1L));
        assertThrows(IllegalArgumentException.class, () -> defaults.withKeepaliveTimeMillis(29_999L));
        assertEquals(30_000L, defaults.withKeepaliveTimeMillis(30_000L).keepaliveTimeMillis());
        assertEquals(0L, defaults.withKeepaliveTimeMillis(0L).keepaliveTimeMillis());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0824")
    void createAppliesCustomPoolOptionsIncludingMinimumIdleClampingAndWrapperToggle() throws Exception {
        Path pwFile = Files.writeString(tempDir.resolve("db.pw"), "secret\n");
        AtomicBoolean reportNonUtf8 = new AtomicBoolean(false);
        Driver h2Driver = h2RedirectDriver(reportNonUtf8, "pool_opts_" + UUID.randomUUID());
        try (JdbcDrivers drivers = new JdbcDrivers("pool-opts-test", DriverCopies.temporaryFiles())) {
            DataSourceFactory factory = new DataSourceFactory(
                    Isolation.DEFAULT,
                    new DataSourceFactory.PoolSettings("opts-pool-" + UUID.randomUUID(), Duration.ofSeconds(2), Duration.ofSeconds(2)));
            ConfiguredDataSources configured = new ConfiguredDataSources(drivers, new TestPrivateStorage(), factory);
            ConnectionSettings account = new ConnectionSettings("jdbc:postgresql://127.0.0.1:55450/commons_test", "sa", "secret"::toCharArray, null, new Properties());
            Function<DataSourceFactory.PoolOptions, HikariDataSource> pool = options -> factory.create(h2Driver, account, UrlCheck.none(), 2, options);
            DatabaseConnectionConfig config = new DatabaseConnectionConfig(
                    "jdbc:postgresql://127.0.0.1:55450/commons_test",
                    "sa",
                    pwFile,
                    tempDir,
                    DatabaseConnectionConfig.TlsPolicy.LOOPBACK_PLAINTEXT,
                    2,
                    Set.of());

            DataSourceFactory.PoolOptions unwrapped = new DataSourceFactory.PoolOptions(500L, 60_000L, 30_000L, 10, false, Set.of(), 0L, false, 0, List.of());
            try (HikariDataSource ds = pool.apply(unwrapped)) {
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

            DataSourceFactory.PoolOptions wrapped = new DataSourceFactory.PoolOptions(300L, 120_000L, 0L, 1, true, Set.of(StartupCheck.ENCODING), 0L, false, 0, List.of());
            try (HikariDataSource ds = pool.apply(wrapped)) {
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

            // verifyEncoding=true must reject non-UTF-8 server encoding; verifyEncoding=false must skip the probe.
            reportNonUtf8.set(true);
            DatabaseException encodingFailure = assertThrows(DatabaseException.class, () -> pool.apply(wrapped).close());
            assertEquals(DatabaseFailure.DB_ENCODING_MISMATCH, encodingFailure.code());
            try (HikariDataSource skipped = pool.apply(new DataSourceFactory.PoolOptions(300L, 60_000L, 0L, 1, false, Set.of(), 0L, false, 0, List.of()))) {
                assertEquals(1, skipped.getMinimumIdle());
            }
            reportNonUtf8.set(false);

            assertThrows(NullPointerException.class, () -> configured.create(nullValue(), wrapped).close());
            assertThrows(NullPointerException.class, () -> configured.create(config, nullValue()).close());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0825")
    void waitUntilFilledHandlesTimeoutInterruptAndEarlyExitOnFullPool() throws SQLException {
        AtomicInteger attempts = new AtomicInteger();
        String waitDb = "jdbc:h2:mem:pool_wait_" + UUID.randomUUID();
        org.h2.Driver warmDriver = new org.h2.Driver();
        try (Connection warm = warmDriver.connect(waitDb, new Properties())) {
            assertFalse(warm.isClosed());
        }
        DataSource slowSecondConnection = new AbstractDataSource() {
            private final org.h2.Driver driver = warmDriver;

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
                return driver.connect(waitDb, new Properties());
            }
        };

        DataSourceFactory.PoolOptions options = new DataSourceFactory.PoolOptions(250L, 60_000L, 0L, 2, false, Set.of(), 0L, false, 0, List.of());
        try (HikariDataSource pool = DataSourceFactory.pool("wait-timeout-" + UUID.randomUUID(), slowSecondConnection, 2, Isolation.DEFAULT, Duration.ofSeconds(1), 2_000L, false, options)) {
            assertTrue(attempts.get() >= 2, "Expected waitUntilFilled to retry unavailable second slot, attempts=" + attempts.get());
            assertEquals(1, pool.getHikariPoolMXBean().getTotalConnections());
        }

        // Interrupt triggered after slot #1 succeeds must exit waitUntilFilled early and keep the interrupt flag (no false-green catch).
        attempts.set(0);
        AtomicBoolean interruptPreserved = new AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<@Nullable Throwable> unexpected = new java.util.concurrent.atomic.AtomicReference<>();
        String interruptDb = "jdbc:h2:mem:pool_wait_int_" + UUID.randomUUID();
        Thread owner = new Thread(() -> {
            Thread self = Thread.currentThread();
            DataSource interruptAfterFirst = new AbstractDataSource() {
                private final org.h2.Driver driver = new org.h2.Driver();

                @Override
                public Connection getConnection() throws SQLException {
                    return getConnection("sa", "");
                }

                @Override
                public Connection getConnection(String username, String password) throws SQLException {
                    if (attempts.incrementAndGet() > 1) {
                        throw new SQLException("Simulated unavailable second slot", "08001");
                    }
                    Connection conn = driver.connect(interruptDb, new Properties());
                    self.interrupt();
                    return conn;
                }
            };
            try (HikariDataSource pool = DataSourceFactory.pool("wait-interrupt-" + UUID.randomUUID(), interruptAfterFirst, 2, Isolation.DEFAULT, Duration.ofSeconds(1), 60_000L, false, options)) {
                assertEquals(2, pool.getMaximumPoolSize());
                interruptPreserved.set(Thread.interrupted());
            } catch (Throwable failure) {
                unexpected.set(failure);
            }
        });
        owner.start();
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> owner.join());
        assertFalse(owner.isAlive());
        assertNull(unexpected.get(), () -> "Unexpected failure: " + unexpected.get());
        assertTrue(interruptPreserved.get(), "waitUntilFilled must restore the thread interrupt flag");

        // FILL_TO_MAXIMUM fills all slots and exits well before the 60s wait budget expires.
        String fillDb = "jdbc:h2:mem:pool_fill_max_" + UUID.randomUUID();
        DataSource fastSource = new AbstractDataSource() {
            private final org.h2.Driver driver = new org.h2.Driver();

            @Override
            public Connection getConnection() throws SQLException {
                return getConnection("sa", "");
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                return driver.connect(fillDb, new Properties());
            }
        };
        DataSourceFactory.PoolOptions fillMax = new DataSourceFactory.PoolOptions(250L, 60_000L, 0L, DataSourceFactory.PoolOptions.FILL_TO_MAXIMUM, false, Set.of(), 0L, false, 0, List.of());
        try (HikariDataSource pool = assertTimeoutPreemptively(
                Duration.ofSeconds(10),
                () -> DataSourceFactory.pool("fill-max-" + UUID.randomUUID(), fastSource, 2, Isolation.DEFAULT, Duration.ofSeconds(1), 60_000L, false, fillMax))) {
            assertEquals(2, pool.getMinimumIdle());
            assertEquals(2, pool.getHikariPoolMXBean().getTotalConnections());
        }
    }

    @Test
    // TODO-CASE The statements for new connections run on every connection of the pool, and one that fails fails create with a database failure.
    void everyConnectionRunsTheInitialStatementsAndOneThatFailsFailsCreate() throws SQLException {
        Driver driver = h2RedirectDriver(new AtomicBoolean(), "pool_init_" + UUID.randomUUID());
        DataSourceFactory factory = new DataSourceFactory(Isolation.DEFAULT,
                new DataSourceFactory.PoolSettings("init-pool-" + UUID.randomUUID(), Duration.ofSeconds(2), Duration.ofSeconds(2)));
        ConnectionSettings account = new ConnectionSettings("jdbc:postgresql://127.0.0.1:55450/commons_test", "sa", "secret"::toCharArray, null, new Properties());
        DataSourceFactory.PoolOptions options = DataSourceFactory.PoolOptions.defaults().withChecks(Set.of()).withConnectionInitSql(List.of("SET @opened = 'yes'"));

        try (HikariDataSource pool = factory.create(driver, account, UrlCheck.none(), 2, options);
                Connection first = pool.getConnection();
                Connection second = pool.getConnection()) {
            for (Connection connection : List.of(first, second)) {
                try (PreparedStatement query = connection.prepareStatement("SELECT @opened"); ResultSet row = query.executeQuery()) {
                    assertTrue(row.next());
                    assertEquals("yes", row.getString(1));
                }
            }
        }

        DataSourceFactory.PoolOptions broken = options.withConnectionInitSql(List.of("SELECT no_such_column"));
        assertThrows(DatabaseException.class, () -> factory.create(driver, account, UrlCheck.none(), 2, broken).close());
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0336")
    void theEmptyTextWrapperIsAlwaysThereForOracleAndOptionalElsewhere() {
        DataSource source = new SimpleDriverDataSource(new org.h2.Driver(), "jdbc:h2:mem:pool_wrap_" + UUID.randomUUID());
        for (boolean oracle : new boolean[] {true, false}) {
            for (boolean asked : new boolean[] {true, false}) {
                DataSourceFactory.PoolOptions options = DataSourceFactory.PoolOptions.defaults().withEmptyTextAsNull(asked);
                try (HikariDataSource pool = DataSourceFactory.pool("wrap-" + UUID.randomUUID(), source, 1, Isolation.DEFAULT, Duration.ofSeconds(1), 10_000L, oracle, options)) {
                    assertEquals(oracle || asked, pool.getDataSource() instanceof EmptyTextAsNullDataSource);
                    assertFalse(pool.isAutoCommit());
                    assertEquals(600_000L, pool.getIdleTimeout());
                }
            }
        }
    }
}
