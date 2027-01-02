// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.annotation.Isolation;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.pool.HikariPool;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.Probes;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/**
 * The way to the connections of one account: a loaded driver ({@link JdbcDrivers}) behind Spring's {@link SimpleDriverDataSource}, which a pool of that account
 * lends from. The times of the pool and its name are the caller's ({@link PoolSettings}). {@link ConfiguredDataSources} takes a {@link DatabaseConnectionConfig} this way.
 *
 * <p>Before the pool is handed out the database's encoding is checked on a connection of its own, taken from the same driver but not from the pool: the pool's borrow
 * wait can be short, and a first TLS handshake on a busy machine can take longer than that once without anything being wrong. The wait of that connection is
 * the driver's own (JDBC has no login timeout of a data source that is not the driver manager's).
 */
@Slf4j
public class DataSourceFactory {
    /**
     * What the caller decides about its pools.
     *
     * @param poolName the name of the pool, which its log lines and threads carry
     * @param borrowWait how long a borrower waits for a connection; more than the 250 ms a connection is given to prove that it is alive
     * @param firstConnectionWait how long a new pool keeps trying to open its first connection: the time of opening, kept apart from the time a borrower waits. It is not a
     *     hard bound on the wait: the pool looks at the time only when an attempt has ended, so one attempt that hangs is bounded by the driver alone (pgjdbc: its connect
     *     timeout of 10 s; Spring's data source has no login timeout of its own). A database that refuses quickly is given up after this time; one that does not answer,
     *     after about this time plus one attempt
     */
    public record PoolSettings(String poolName, Duration borrowWait, Duration firstConnectionWait) {
    }

    /**
     * Pool tuning and connection behavior options supplied per pool.
     *
     * @param validationTimeoutMillis connection liveness validation timeout in milliseconds (at least 250)
     * @param maxLifetimeMillis maximum connection lifetime in milliseconds ({@code 0} for infinite)
     * @param keepaliveTimeMillis idle connection keepalive interval in milliseconds ({@code 0} to disable, else at least 30 seconds: HikariCP turns a shorter one off
     *     with a warning)
     * @param minimumIdle desired minimum idle connections, or {@link #FILL_TO_MAXIMUM} ({@code -1}) to match the pool size
     * @param emptyTextAsNull whether an empty text is written as {@code NULL} ({@link EmptyTextAsNullDataSource}) on a product other than Oracle, which always does: Oracle
     *     takes an empty text for {@code NULL} itself and its long texts are bound as {@code Clob}
     * @param checks what is asked of the database before the pool is handed out
     * @param idleTimeoutMillis how long a connection above {@code minimumIdle} stays idle ({@code 0} for ever, else at least 10 seconds)
     * @param autoCommit the auto-commit of the pool's connections. Off by default: then a write outside a transaction is not kept, the pool rolls it back
     * @param minimumMajorVersion the oldest major version of the server the application takes; {@code 0} for this library's own ({@link DatabaseProduct#minimumVersion})
     * @param connectionInitSql statements every connection of the pool runs when it is opened, in order; the application's own text, never built from input. The checks of
     *     {@code checks} are asked before them. One that fails fails {@code create} at once, without the wait for a first connection
     */
    public record PoolOptions(
            long validationTimeoutMillis,
            long maxLifetimeMillis,
            long keepaliveTimeMillis,
            int minimumIdle,
            boolean emptyTextAsNull,
            Set<StartupCheck> checks,
            long idleTimeoutMillis,
            boolean autoCommit,
            int minimumMajorVersion,
            List<String> connectionInitSql) {
        /** Default HikariCP validation timeout (250 ms). */
        public static final long DEFAULT_VALIDATION_TIMEOUT_MILLIS = 250L;
        /** Default HikariCP max lifetime (30 minutes). */
        public static final long DEFAULT_MAX_LIFETIME_MILLIS = 1_800_000L;
        /** Default HikariCP keepalive interval (2 minutes). */
        public static final long DEFAULT_KEEPALIVE_TIME_MILLIS = 120_000L;
        /** Default HikariCP idle timeout (10 minutes). */
        public static final long DEFAULT_IDLE_TIMEOUT_MILLIS = 600_000L;
        /** Sentinel instructing the pool to set {@code minimumIdle} equal to {@code maximumPoolSize}. */
        public static final int FILL_TO_MAXIMUM = -1;

        /**
         * Validates option ranges and copies the checks and the statements.
         *
         * @throws IllegalArgumentException if any timeout, {@code minimumIdle} or {@code minimumMajorVersion} is out of range
         */
        public PoolOptions {
            if (validationTimeoutMillis < DEFAULT_VALIDATION_TIMEOUT_MILLIS) {
                throw new IllegalArgumentException("validationTimeoutMillis must be at least " + DEFAULT_VALIDATION_TIMEOUT_MILLIS + ".");
            }
            if (maxLifetimeMillis < 0L) {
                throw new IllegalArgumentException("maxLifetimeMillis must not be negative.");
            }
            if (keepaliveTimeMillis != 0L && keepaliveTimeMillis < 30_000L) {
                throw new IllegalArgumentException("keepaliveTimeMillis must be 0 or at least 30000.");
            }
            if (minimumIdle < FILL_TO_MAXIMUM) {
                throw new IllegalArgumentException("minimumIdle must be >= -1.");
            }
            if (idleTimeoutMillis != 0L && idleTimeoutMillis < 10_000L) {
                throw new IllegalArgumentException("idleTimeoutMillis must be 0 or at least 10000.");
            }
            if (minimumMajorVersion < 0) {
                throw new IllegalArgumentException("minimumMajorVersion must not be negative.");
            }
            checks = Set.copyOf(checks);
            connectionInitSql = List.copyOf(connectionInitSql);
        }

        /**
         * The default options: 250 ms validation, 30 min max lifetime, 2 min keepalive, 10 min idle timeout, fixed pool size, auto-commit off, empty text as {@code NULL} on
         * Oracle alone, and every {@link StartupCheck}.
         *
         * @return the default {@link PoolOptions}
         */
        public static PoolOptions defaults() {
            return new PoolOptions(
                    DEFAULT_VALIDATION_TIMEOUT_MILLIS,
                    DEFAULT_MAX_LIFETIME_MILLIS,
                    DEFAULT_KEEPALIVE_TIME_MILLIS,
                    FILL_TO_MAXIMUM,
                    false,
                    EnumSet.allOf(StartupCheck.class),
                    DEFAULT_IDLE_TIMEOUT_MILLIS,
                    false,
                    0,
                    List.of());
        }

        /**
         * These options with another validation timeout.
         *
         * @param value the timeout in milliseconds
         * @return the changed options
         */
        public PoolOptions withValidationTimeoutMillis(long value) {
            return new PoolOptions(value, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, checks, idleTimeoutMillis, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with another maximum lifetime.
         *
         * @param value the lifetime in milliseconds, {@code 0} for infinite
         * @return the changed options
         */
        public PoolOptions withMaxLifetimeMillis(long value) {
            return new PoolOptions(validationTimeoutMillis, value, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, checks, idleTimeoutMillis, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with another keepalive interval.
         *
         * @param value the interval in milliseconds, {@code 0} to disable
         * @return the changed options
         */
        public PoolOptions withKeepaliveTimeMillis(long value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, value, minimumIdle, emptyTextAsNull, checks, idleTimeoutMillis, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with another minimum of idle connections.
         *
         * @param value the minimum, or {@link #FILL_TO_MAXIMUM}
         * @return the changed options
         */
        public PoolOptions withMinimumIdle(int value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, value, emptyTextAsNull, checks, idleTimeoutMillis, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with an empty text written as {@code NULL} or as it is.
         *
         * @param value whether an empty text is {@code NULL} on a product other than Oracle too
         * @return the changed options
         */
        public PoolOptions withEmptyTextAsNull(boolean value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, value, checks, idleTimeoutMillis, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with other start-up checks.
         *
         * @param value what is asked of the database
         * @return the changed options
         */
        public PoolOptions withChecks(Set<StartupCheck> value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, value, idleTimeoutMillis, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with another idle timeout.
         *
         * @param value the timeout in milliseconds, {@code 0} for ever
         * @return the changed options
         */
        public PoolOptions withIdleTimeoutMillis(long value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, checks, value, autoCommit, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with another auto-commit.
         *
         * @param value the auto-commit of the pool's connections
         * @return the changed options
         */
        public PoolOptions withAutoCommit(boolean value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, checks, idleTimeoutMillis, value, minimumMajorVersion, connectionInitSql);
        }

        /**
         * These options with another oldest server version.
         *
         * @param value the oldest major version, {@code 0} for the library's own
         * @return the changed options
         */
        public PoolOptions withMinimumMajorVersion(int value) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, checks, idleTimeoutMillis, autoCommit, value, connectionInitSql);
        }

        /**
         * These options with other statements for new connections.
         *
         * @param statements run on every connection when it is opened, in order
         * @return the changed options
         */
        public PoolOptions withConnectionInitSql(List<String> statements) {
            return new PoolOptions(validationTimeoutMillis, maxLifetimeMillis, keepaliveTimeMillis, minimumIdle, emptyTextAsNull, checks, idleTimeoutMillis, autoCommit,
                    minimumMajorVersion, statements);
        }
    }

    /** How often a new pool is made anew when its first connection is lost while the pool sets it up; {@link PoolSettings#firstConnectionWait} bounds all of them together. */
    private static final int FIRST_CONNECTION_SETUPS = 3;
    /** The SQLSTATE class of a connection that is lost or was never there. */
    private static final String CONNECTION_EXCEPTION_CLASS = "08";

    private final Isolation isolation;
    private final PoolSettings settings;

    /**
     * Creates a data source factory.
     *
     * @param isolation the isolation level of the transactions, in Spring's {@link Isolation}. {@link Isolation#DEFAULT} leaves the level to
     *     the database
     * @param settings what the caller decides about its pools
     */
    public DataSourceFactory(Isolation isolation, PoolSettings settings) {
        this.isolation = isolation;
        this.settings = settings;
    }

    /**
     * The checked pool of one account; a failed start-up check ({@link PoolOptions#checks}, the login) is a {@code DatabaseException}. It does not change the JVM-global
     * HikariCP system properties.
     *
     * @param driver the loaded driver
     * @param connection the account and its schema
     * @param urlCheck what is asked of the URL; {@link UrlCheck#none()} to ask nothing
     * @param poolSize the most connections of the pool
     * @param options pool tuning and connection options
     * @return the initialized connection pool
     */
    public HikariDataSource create(Driver driver, ConnectionSettings connection, UrlCheck urlCheck, int poolSize, PoolOptions options) {
        Objects.requireNonNull(options, "options");
        return checkedPool(direct(driver, connection, urlCheck), connection.url(), poolSize, options);
    }

    private HikariDataSource checkedPool(DataSource direct, String url, int poolSize, PoolOptions options) {
        Set<StartupCheck> checks = options.checks();
        List<String> init = options.connectionInitSql();
        // A statement for new connections that fails does so on this connection, at once: the pool would try again until the time of its first connection had passed.
        if (!checks.isEmpty() || !init.isEmpty()) {
            try (Connection check = direct.getConnection()) {
                check.setAutoCommit(false);
                DataSource one = new SingleConnectionDataSource(check, true);
                if (checks.contains(StartupCheck.PRODUCT)) {
                    requireProduct(one, url, options.minimumMajorVersion());
                }
                if (checks.contains(StartupCheck.ENCODING)) {
                    verifyEncoding(one);
                }
                if (checks.contains(StartupCheck.UTC)) {
                    DatabaseClock.requireUtc(one, Clock.systemUTC());
                }
                // After the checks: they ask what the database is set to, not what these statements set for a session.
                InitializedDataSource.run(check, init);
            } catch (SQLException failure) {
                throw SqlErrors.map(failure, false);
            } catch (DatabaseException refused) {
                throw refused;
            } catch (DataAccessException failure) {
                throw SqlErrors.map(failure, false);
            }
        }
        DataSource source = init.isEmpty() ? direct : new InitializedDataSource(direct, init);
        return pool(settings.poolName(), source, poolSize, isolation, settings.borrowWait(), settings.firstConnectionWait().toMillis(),
                DatabaseProduct.ofJdbcUrl(url) == DatabaseProduct.ORACLE, options);
    }

    /**
     * Connections that no pool owns, from the caller's own settings.
     *
     * @param driver the loaded driver
     * @param connection the account and its schema
     * @param urlCheck what is asked of the URL; {@link UrlCheck#none()} to ask nothing
     * @return an unpooled data source, whose connections are in the settings' schema
     * @throws DatabaseException when the URL is refused, the driver does not take it, or a schema is named for a product whose driver cannot set one
     */
    public DataSource direct(Driver driver, ConnectionSettings connection, UrlCheck urlCheck) {
        SimpleDriverDataSource source = unpooled(driver, connection, urlCheck);
        String schema = connection.schema();
        return schema == null ? source : new SchemaDataSource(source, schema);
    }

    /** {@link #direct} without the schema: the checks and the account. */
    SimpleDriverDataSource unpooled(Driver driver, ConnectionSettings connection, UrlCheck urlCheck) {
        urlCheck.check(connection.url());
        try {
            if (!driver.acceptsURL(connection.url())) {
                throw new DatabaseException(DatabaseFailure.DB_DRIVER_REJECTS_URL, "The driver " + driver.getClass().getName() + " does not accept the JDBC URL.");
            }
        } catch (SQLException failure) {
            throw new DatabaseException(DatabaseFailure.DB_DRIVER_REJECTS_URL, "The driver " + driver.getClass().getName() + " could not tell whether it accepts the JDBC URL.", failure);
        }
        String schema = connection.schema();
        if (schema != null && !DatabaseProduct.ofJdbcUrl(connection.url()).dialect().setsSessionSchema()) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The driver of " + DatabaseProduct.ofJdbcUrl(connection.url()) + " cannot set a schema on a connection: name the database in the URL or set the account's default schema.");
        }
        return source(driver, connection.url(), connection.user(), connection.password().get(), connection.extra());
    }

    /** The one place a password becomes the driver's String; the characters are cleared here. */
    private static SimpleDriverDataSource source(Driver driver, String url, String user, char @Nullable [] password, Properties extra) {
        SimpleDriverDataSource source = new SimpleDriverDataSource(driver, url);
        source.setUsername(user);
        if (password != null) {
            // The driver's API takes the password as a String: the one place the secret becomes text (ceiling: a String cannot be cleared).
            try {
                source.setPassword(new String(password));
            } finally {
                SecretValue.clear(password);
            }
        }
        Properties properties = new Properties();
        properties.putAll(extra);
        properties.putAll(driverProperties(url));
        source.setConnectionProperties(properties);
        return source;
    }

    /**
     * Refuses a server that is not the product the URL names, or is older than this library's SQL or the application takes.
     *
     * @param dataSource the database to ask
     * @param url the configured JDBC URL
     * @param minimumMajor the oldest major version the application takes; {@code 0} for {@link DatabaseProduct#minimumVersion} alone
     * @throws DatabaseException DATABASE_PRODUCT_MISMATCH, UNSUPPORTED_DATABASE_PRODUCT or DB_VERSION_TOO_OLD
     */
    public static void requireProduct(DataSource dataSource, String url, int minimumMajor) {
        Probes.ask(dataSource, connection -> {
            var metadata = connection.getMetaData();
            DatabaseProduct.requireSame(url, metadata.getDatabaseProductName());
            DatabaseProduct product = DatabaseProduct.ofJdbcUrl(url);
            Runtime.Version oldest = product.minimumVersion();
            int major = metadata.getDatabaseMajorVersion();
            int minor = metadata.getDatabaseMinorVersion();
            if (major < Math.max(minimumMajor, oldest.feature()) || major == oldest.feature() && minor < oldest.interim()) {
                String needed = minimumMajor > oldest.feature() ? String.valueOf(minimumMajor) : oldest.toString();
                String server = String.valueOf(metadata.getDatabaseProductVersion());
                throw new DatabaseException(DatabaseFailure.DB_VERSION_TOO_OLD, null, DatabaseException.Effect.NONE,
                        "The " + product + " server is version " + major + "." + minor + "; at least " + needed + " is needed.", null,
                        Map.of("actual", server, "minimum", needed));
            }
            return product;
        });
    }

    /** Driver options of one product that no JDBC setting stands for. */
    private static Properties driverProperties(String url) {
        Properties properties = new Properties();
        switch (DatabaseProduct.ofJdbcUrl(url)) {
            // pgjdbc: the server's DETAIL line quotes the row ("Failing row contains ..."); the exception text goes to the log file.
            case POSTGRESQL -> properties.setProperty("logServerErrorDetail", "false");
            // Connector/J of MySQL and of MariaDB: off by default, stated so. The first puts the statement with its values into the message of an exception, the second the
            // server's InnoDB status, which quotes rows.
            case MYSQL, MARIADB -> {
                properties.setProperty("dumpQueriesOnException", "false");
                properties.setProperty("includeInnodbStatusInDeadlockExceptions", "false");
            }
            // Applies to TCPS only (OracleConnection, CONNECTION_PROPERTY_THIN_SSL_SERVER_DN_MATCH): older drivers leave the match of the server's name off by default.
            case ORACLE -> properties.setProperty("oracle.net.ssl_server_dn_match", "true");
            // No option of these drivers that leaves the values of a row out of an error message is documented.
            case H2, DB2, SQLSERVER -> {
            }
        }
        return properties;
    }

    static HikariDataSource pool(String name, DataSource source, int size, Isolation isolation, Duration borrowWait, long firstConnectionMillis, boolean longTextAsClob) {
        return pool(name, source, size, isolation, borrowWait, firstConnectionMillis, longTextAsClob, PoolOptions.defaults());
    }

    static HikariDataSource pool(String name, DataSource source, int size, Isolation isolation, Duration borrowWait, long firstConnectionMillis, boolean longTextAsClob, PoolOptions options) {
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName(name);
        // longTextAsClob is Oracle, whose wrapper is not a choice: its long texts must be bound as Clob.
        hikari.setDataSource(longTextAsClob || options.emptyTextAsNull() ? new EmptyTextAsNullDataSource(source, longTextAsClob) : source);
        hikari.setAutoCommit(options.autoCommit());
        hikari.setIdleTimeout(options.idleTimeoutMillis());
        hikari.setMaximumPoolSize(size);
        int effectiveMinimumIdle = options.minimumIdle() == PoolOptions.FILL_TO_MAXIMUM ? size : Math.min(options.minimumIdle(), size);
        hikari.setMinimumIdle(effectiveMinimumIdle);
        hikari.setConnectionTimeout(borrowWait.toMillis());
        hikari.setValidationTimeout(options.validationTimeoutMillis());
        hikari.setMaxLifetime(options.maxLifetimeMillis());
        hikari.setKeepaliveTime(options.keepaliveTimeMillis());
        // No leak detection (HikariCP's default, 0): with a threshold set, every borrow fills in the stack of a new exception and schedules a task, to log a warning for a
        // connection held past the threshold. That cost is paid on each borrow whether a warning ever comes or not, which is what a pool is there to make cheap; a statement
        // that runs long is ended by the statement timeout, and a connection held across other work is a defect the review and the tests find, not a log line.
        // The isolation the caller chose, on every DBMS: the default of the databases differs (PostgreSQL: read committed, MariaDB and MySQL: repeatable read), and what the stores write
        // is decided by the row locks and the constraints of the isolation the caller names. HikariCP takes the name of the constant of java.sql.Connection ("the constant name
        // from the Connection class such as TRANSACTION_READ_COMMITTED", its documentation of transactionIsolation), which is the name of Spring's Isolation constant
        // behind "TRANSACTION_". Applied once to each connection the pool opens, not on every borrow.
        if (isolation != Isolation.DEFAULT) {
            hikari.setTransactionIsolation("TRANSACTION_" + isolation.name());
        }
        // The connections are made here, before the pool is handed out, with their own time (firstConnectionMillis), not in a borrow: a borrow waits
        // connectionTimeout (the borrow wait), and opening a connection (a backend process the server starts, the SCRAM exchange, the pool's setup of the
        // connection) can take longer than that on a busy machine without anything being wrong. A pool that started empty made its first borrower wait for the whole
        // opening within that wait. A database the pool still cannot reach once firstConnectionMillis has passed is STORE_UNREACHABLE, as the check connection before it
        // would be; the time is read between attempts, so an attempt that hangs ends only by the driver's own timeout (see PoolSettings).
        // Auto-commit is off by default (PoolOptions): every write then belongs to a transaction, and one outside a transaction is rolled back when the connection returns.
        // HikariCP tries again only when the opening fails. A connection it opened and then lost while it set it up (the setup runs under validationTimeout, so one slow answer
        // makes the driver close it) ends the pool at once, whatever time is left; the pool is then made anew here, within the same time.
        long started = System.nanoTime();
        RetryTemplate setups = new RetryTemplate(RetryPolicy.builder().maxRetries(FIRST_CONNECTION_SETUPS - 1).delay(Duration.ZERO).timeout(Duration.ofMillis(firstConnectionMillis))
                .predicate(failure -> failure instanceof HikariPool.PoolInitializationException && isConnectionLost(failure.getCause())).build());
        try {
            HikariDataSource created = setups.invoke(() -> {
                // At least 1 ms: HikariCP reads 0 as "do not fail".
                hikari.setInitializationFailTimeout(Math.max(1, firstConnectionMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)));
                return new HikariDataSource(hikari);
            });
            waitUntilFilled(created, effectiveMinimumIdle, started, firstConnectionMillis);
            return created;
        } catch (HikariPool.PoolInitializationException unreachable) {
            LOG.warn("The first connection of the pool {} could not be opened", name, unreachable);
            if (unreachable.getCause() instanceof SQLException failure) {
                throw SqlErrors.map(failure, false);
            }
            throw new DatabaseException(DatabaseFailure.STORE_UNREACHABLE, "The database cannot be reached.", unreachable);
        }
    }

    /**
     * Waits up to the remaining {@code firstConnectionMillis} budget for a newly created pool to
     * reach {@code targetConnections} without mutating JVM-global HikariCP system properties.
     */
    private static void waitUntilFilled(HikariDataSource pool, int targetConnections, long startedNanos, long firstConnectionMillis) {
        if (targetConnections <= 1 || firstConnectionMillis <= 1L) {
            return;
        }
        while (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos) < firstConnectionMillis
                && pool.getHikariPoolMXBean().getTotalConnections() < targetConnections) {
            try {
                Thread.sleep(50L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private static boolean isConnectionLost(Throwable cause) {
        return cause instanceof SQLException failure && failure.getSQLState() != null && failure.getSQLState().startsWith(CONNECTION_EXCEPTION_CLASS);
    }

    /**
     * Two Korean syllables and an emoji: three characters (code points), 10 bytes in UTF-8, four UTF-16 units. A Korean code page (EUC_KR, KO16MSWIN949, Korean_Wansung, CP949) holds
     * the syllables and not the emoji, which no legacy code page has; so the text tells UTF-8 from a Korean database.
     */
    private static final String ENCODING_PROBE = "한글😀";

    /**
     * Text is UTF-8 from end to end; a database in another encoding cannot hold it, and is refused before anything else. The check is a query, not a setting of one DBMS (the dialect's
     * spelling of it, {@link SqlDialect#encodingProbe}): the database is asked how many characters the probe has and what it gives back of it cast to a variable-length
     * character type. A database that cannot take the text (the statement fails with a data exception, {@link SqlDialect#refusesText}), one that does not read it as UTF-8
     * (PostgreSQL's SQL_ASCII counts its bytes) and one whose type loses a character (the value comes back changed) are refused. Any other failure of the probe (a lost
     * connection, a timeout, a statement the server rejects) is that failure and not an encoding. MariaDB and MySQL cast in the connection's character set, so their schema's and
     * the server's default character sets are asked as well ({@link SqlDialect#schemaCharsetProbe}). A connection that is in the caller's transaction is not rolled back.
     *
     * @param dataSource the database to ask
     * @return what the database answered
     * @throws DatabaseException {@link DatabaseFailure#DB_ENCODING_MISMATCH}, or a mapped store failure
     */
    public static EncodingAnswer verifyEncoding(DataSource dataSource) {
        return Probes.ask(dataSource, connection -> {
            SqlDialect dialect = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect();
            try {
                // The query is the dialect's (SQL Server has no CHAR_LENGTH): it returns the count and the value of the text cast to the schema's kind of VARCHAR.
                EncodingAnswer answer = checkClient(connection).sql(dialect.encodingProbe()).param(ENCODING_PROBE).param(ENCODING_PROBE)
                        .query((row, _) -> new EncodingAnswer(row.getInt(1), row.getString(2))).single();
                judgeEncoding(answer, dialect.countsCodePoints());
                Optional<String> charsetQuery = dialect.schemaCharsetProbe();
                if (charsetQuery.isPresent()) {
                    List<CharacterSets> sets = checkClient(connection).sql(charsetQuery.get())
                            .query((row, _) -> new CharacterSets(row.getString(1), row.getString(2), row.getInt(3) == 1)).list();
                    if (sets.isEmpty()) {
                        throw new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, "The database has no current schema whose character set could be read.");
                    }
                    judgeCharacterSets(sets.getFirst());
                }
                return answer;
            } catch (DatabaseException refused) {
                throw refused;
            } catch (DataAccessException failure) {
                if (refusesText(failure, dialect)) {
                    throw new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, firstSqlState(failure), DatabaseException.Effect.NONE,
                            "The database cannot take UTF-8 text.", failure);
                }
                throw SqlErrors.map(failure, false);
            }
        });
    }

    /**
     * Before the migrations: a database whose pages are too small for the keys of the tables is refused with what to do, before a script fails half way. Nothing is asked of a product
     * whose keys do not depend on the page size.
     *
     * @param dataSource the database to ask; a connection that is in the caller's transaction is not rolled back
     * @param minimumPageBytes the page size a database whose product asks for one ({@link SqlDialect#pageSizeProbe}) must have at least: the longest keys of the schema
     *     need it
     * @throws DatabaseException DB_PAGE_SIZE_TOO_SMALL, or a mapped store failure
     */
    public static void verifyPageSize(DataSource dataSource, int minimumPageBytes) {
        Probes.ask(dataSource, connection -> {
            Optional<String> probe = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect().pageSizeProbe();
            if (probe.isEmpty()) {
                return Boolean.FALSE;
            }
            int bytes = checkClient(connection).sql(probe.get()).query((row, _) -> row.getInt(1)).single();
            if (bytes < minimumPageBytes) {
                throw new DatabaseException(DatabaseFailure.DB_PAGE_SIZE_TOO_SMALL, "The database's page size is " + bytes + " bytes and the schema needs " + minimumPageBytes
                        + ": create a new database with pages of at least that size (for Db2, CREATE DATABASE <name> PAGESIZE " + minimumPageBytes / 1024 + " K). The page size of an existing database cannot be changed. "
                        + "Nothing was applied.");
            }
            return Boolean.TRUE;
        });
    }

    /**
     * Whether a failure says that the database cannot take the text: the first SQLSTATE of the first {@link SQLException} behind it, over that exception's next exceptions.
     * Both walks end where a chain turns back on itself.
     */
    static boolean refusesText(Throwable failure, SqlDialect dialect) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof SQLException first) {
                for (SQLException next = first; next != null; next = next.getNextException()) {
                    if (next.getSQLState() != null) {
                        return dialect.refusesText(next.getSQLState(), next.getErrorCode());
                    }
                    if (next.getNextException() != null && !seen.add(next.getNextException())) {
                        return false;
                    }
                }
                return false;
            }
        }
        return false;
    }

    /** The SQLSTATE {@link #refusesText} judged: the first one of the first {@link SQLException} behind the failure, or {@code null}. */
    private static @Nullable String firstSqlState(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (cause instanceof SQLException first) {
                Set<SQLException> walked = Collections.newSetFromMap(new IdentityHashMap<>());
                for (SQLException next = first; next != null && walked.add(next); next = next.getNextException()) {
                    if (next.getSQLState() != null) {
                        return next.getSQLState();
                    }
                }
                return null;
            }
        }
        return null;
    }

    /**
     * What the database answered to the encoding probe.
     *
     * @param characters the characters it counts in the probe text
     * @param value the text it gives back
     */
    public record EncodingAnswer(int characters, String value) {
    }

    /**
     * Both must be the text's own: a count of bytes is a database that does not read UTF-8, and another value (such as {@code ?} for the emoji) is a type whose code page has no such
     * text. The count is not judged where {@link SqlDialect#countsCodePoints} is false.
     */
    static void judgeEncoding(EncodingAnswer answer, boolean countsCodePoints) {
        int expected = ENCODING_PROBE.codePointCount(0, ENCODING_PROBE.length());
        if (countsCodePoints && answer.characters() != expected) {
            throw encodingMismatch("The database does not read UTF-8 text: " + expected + " characters count as " + answer.characters() + ".", answered(answer));
        }
        if (!ENCODING_PROBE.equals(answer.value())) {
            throw encodingMismatch("The database's character type does not keep UTF-8 text: it gives back '" + answer.value() + "'.", answered(answer));
        }
    }

    private static Map<String, Object> answered(EncodingAnswer answer) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("characters", answer.characters());
        details.put("value", String.valueOf(answer.value()));
        return details;
    }

    private static DatabaseException encodingMismatch(String message, Map<String, Object> details) {
        return new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, null, DatabaseException.Effect.NONE, message, null, details);
    }

    /**
     * What MariaDB and MySQL answered to {@link SqlDialect#schemaCharsetProbe}: the schema's and the server's default character set names, and the database's own verdict
     * on whether both are utf8mb4 (the names are for the message; the name is not compared here, so what spelling or case the database gives it does not matter).
     */
    record CharacterSets(String schemaSet, String serverSet, boolean utf8mb4) {
    }

    /** MariaDB and MySQL: refused unless the database says the schema's and the server's default character sets are utf8mb4, the one that holds a 4-byte character ({@code utf8mb3} and its alias {@code utf8} do not). */
    static void judgeCharacterSets(CharacterSets answer) {
        if (!answer.utf8mb4()) {
            throw encodingMismatch("The database's default character set is " + answer.schemaSet() + " and the server's is " + answer.serverSet()
                    + "; both must be utf8mb4, which holds every character.", Map.of("schemaSet", String.valueOf(answer.schemaSet()), "serverSet", String.valueOf(answer.serverSet())));
        }
    }

    /** A client over the one connection the start-up check opened (it stays open, auto-commit off): Spring runs the statement and reads the row. */
    static JdbcClient checkClient(Connection connection) {
        return JdbcClient.create(new SingleConnectionDataSource(connection, true));
    }
}
