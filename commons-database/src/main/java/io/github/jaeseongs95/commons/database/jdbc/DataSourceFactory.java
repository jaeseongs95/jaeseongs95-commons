// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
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
import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/**
 * The way to the connections of one account: the user's driver ({@link JdbcDrivers}) behind Spring's {@link SimpleDriverDataSource}, which a pool of that account
 * lends from. The times of the pool and its name are the caller's ({@link PoolSettings}).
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
     * Pool tuning and connection behavior options supplied per {@link #create(DatabaseConnectionConfig, PoolOptions)} call.
     *
     * @param validationTimeoutMillis connection liveness validation timeout in milliseconds (at least 250)
     * @param maxLifetimeMillis maximum connection lifetime in milliseconds ({@code 0} for infinite)
     * @param keepaliveTimeMillis idle connection keepalive interval in milliseconds ({@code 0} to disable)
     * @param minimumIdle desired minimum idle connections, or {@link #FILL_TO_MAXIMUM} ({@code -1}) to match {@code config.poolSize()}
     * @param emptyTextAsNull whether to wrap the data source with {@link EmptyTextAsNullDataSource}
     * @param verifyEncoding whether to run {@link #verifyEncoding(Connection)} before handing out the pool
     */
    public record PoolOptions(
            long validationTimeoutMillis,
            long maxLifetimeMillis,
            long keepaliveTimeMillis,
            int minimumIdle,
            boolean emptyTextAsNull,
            boolean verifyEncoding) {
        /** Default HikariCP validation timeout (250 ms). */
        public static final long DEFAULT_VALIDATION_TIMEOUT_MILLIS = 250L;
        /** Default HikariCP max lifetime (30 minutes). */
        public static final long DEFAULT_MAX_LIFETIME_MILLIS = 1_800_000L;
        /** Default HikariCP keepalive interval (2 minutes). */
        public static final long DEFAULT_KEEPALIVE_TIME_MILLIS = 120_000L;
        /** Sentinel instructing the pool to set {@code minimumIdle} equal to {@code maximumPoolSize}. */
        public static final int FILL_TO_MAXIMUM = -1;

        /**
         * Validates option ranges.
         *
         * @throws IllegalArgumentException if any timeout or {@code minimumIdle} value is out of range
         */
        public PoolOptions {
            if (validationTimeoutMillis < DEFAULT_VALIDATION_TIMEOUT_MILLIS) {
                throw new IllegalArgumentException("validationTimeoutMillis must be at least " + DEFAULT_VALIDATION_TIMEOUT_MILLIS + ".");
            }
            if (maxLifetimeMillis < 0L) {
                throw new IllegalArgumentException("maxLifetimeMillis must not be negative.");
            }
            if (keepaliveTimeMillis < 0L) {
                throw new IllegalArgumentException("keepaliveTimeMillis must not be negative.");
            }
            if (minimumIdle < FILL_TO_MAXIMUM) {
                throw new IllegalArgumentException("minimumIdle must be >= -1.");
            }
        }

        /**
         * Returns the default pool options matching historical behavior (250 ms validation, 30 min max
         * lifetime, 2 min keepalive, fixed pool size, empty-text-as-null enabled, encoding check enabled).
         *
         * @return the default {@link PoolOptions}
         */
        public static PoolOptions defaults() {
            return new PoolOptions(
                    DEFAULT_VALIDATION_TIMEOUT_MILLIS,
                    DEFAULT_MAX_LIFETIME_MILLIS,
                    DEFAULT_KEEPALIVE_TIME_MILLIS,
                    FILL_TO_MAXIMUM,
                    true,
                    true);
        }
    }

    /** How often a new pool is made anew when its first connection is lost while the pool sets it up; {@link PoolSettings#firstConnectionWait} bounds all of them together. */
    private static final int FIRST_CONNECTION_SETUPS = 3;
    /** The SQLSTATE class of a connection that is lost or was never there. */
    private static final String CONNECTION_EXCEPTION_CLASS = "08";

    private final JdbcDrivers drivers;
    private final Isolation isolation;
    private final PrivateStorage storages;
    private final PoolSettings settings;

    /**
     * Creates a data source factory.
     *
     * @param drivers the user-provided JDBC driver loader
     * @param isolation the isolation level of the transactions, in Spring's {@link Isolation}. {@link Isolation#DEFAULT} leaves the level to
     *     the database
     * @param storages the port of the storage of secrets, through which the password file is read
     * @param settings what the caller decides about its pools
     */
    public DataSourceFactory(JdbcDrivers drivers, Isolation isolation, PrivateStorage storages, PoolSettings settings) {
        this.drivers = drivers;
        this.isolation = isolation;
        this.storages = storages;
        this.settings = settings;
    }

    /**
     * The checked pool of the one account using {@link PoolOptions#defaults()}; a failed start-up check
     * (the driver, the encoding, the login) is a {@code DatabaseException}.
     *
     * @param config the verified database connection configuration
     * @return the initialized connection pool
     */
    public HikariDataSource create(DatabaseConnectionConfig config) {
        return create(config, PoolOptions.defaults());
    }

    /**
     * Creates a connection pool for {@code config} applying {@code options}; does not mutate JVM-global
     * HikariCP system properties.
     *
     * @param config the verified database connection configuration
     * @param options pool tuning and wrapper options
     * @return the initialized connection pool
     * @throws NullPointerException if either argument is {@code null}
     */
    public HikariDataSource create(DatabaseConnectionConfig config, PoolOptions options) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(options, "options");
        SimpleDriverDataSource direct = direct(config);
        if (options.verifyEncoding()) {
            try (Connection check = direct.getConnection()) {
                check.setAutoCommit(false);
                verifyEncoding(check);
            } catch (SQLException failure) {
                throw SqlErrors.map(failure, false);
            } catch (DataAccessException failure) {
                throw SqlErrors.map(failure, false);
            }
        }
        return pool(settings.poolName(), direct, config.poolSize(), isolation, settings.borrowWait(),
                settings.firstConnectionWait().toMillis(),
                DatabaseProduct.ofJdbcUrl(config.jdbcUrl()) == DatabaseProduct.ORACLE,
                options);
    }

    /**
     * Connections of the one account that no pool owns (the migrations and the account's own commands): the user's driver, the URL, the user and the password read from its file.
     *
     * @param config the verified database connection configuration
     * @return a direct, unpooled data source
     * @throws DatabaseException DB_DRIVER_NOT_FOUND or DB_DRIVER_REJECTS_URL when the driver at the user's path cannot serve the URL, DB_CREDENTIAL_UNREADABLE for the password file
     */
    public SimpleDriverDataSource direct(DatabaseConnectionConfig config) {
        Driver driver = drivers.find(config.driverPath(), config.jdbcUrl());
        SimpleDriverDataSource source = new SimpleDriverDataSource(driver, config.jdbcUrl());
        source.setUsername(config.ownerUser());
        // The driver's API takes the password as a String: the one place the secret becomes text, from the file the port of the storage of secrets reads (ceiling: a String cannot be cleared).
        SecretValue password = Credentials.read(config.ownerPasswordRef(), storages);
        try {
            char[] characters = password.reveal();
            try {
                source.setPassword(new String(characters));
            } finally {
                SecretValue.clear(characters);
            }
        } finally {
            password.destroy();
        }
        source.setConnectionProperties(driverProperties(config));
        return source;
    }

    /** Driver options of one product that no JDBC setting stands for. */
    private static Properties driverProperties(DatabaseConnectionConfig config) {
        Properties properties = new Properties();
        switch (DatabaseProduct.ofJdbcUrl(config.jdbcUrl())) {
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
        hikari.setDataSource(options.emptyTextAsNull() ? new EmptyTextAsNullDataSource(source, longTextAsClob) : source);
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
        // Auto-commit stays on (the pool's and Spring's default): a transaction turns it off for its own length (JdbcTransactionManager) and a
        // statement outside one commits by itself. A pool that lends connections with auto-commit off would lose such a statement silently.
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
     * character type. A database that cannot take the text (the statement fails), one that does not read it as UTF-8 (PostgreSQL's SQL_ASCII counts its bytes) and one whose type loses
     * a character (the value comes back changed) are refused. MariaDB and MySQL cast in the connection's character set, so their schema's and the server's default character sets are asked as
     * well ({@link SqlDialect#schemaCharsetProbe}).
     *
     * @param connection the open JDBC connection to check
     * @throws SQLException when metadata inspection or rollback fails
     */
    public static void verifyEncoding(Connection connection) throws SQLException {
        SqlDialect dialect = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect();
        try {
            // The query is the dialect's (SQL Server has no CHAR_LENGTH): it returns the count and the value of the text cast to the schema's kind of VARCHAR.
            EncodingProbe answer = checkClient(connection).sql(dialect.encodingProbe()).param(ENCODING_PROBE).param(ENCODING_PROBE)
                    .query((row, _) -> new EncodingProbe(row.getInt(1), row.getString(2))).single();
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
        } catch (DatabaseException refused) {
            // Before DataAccessException, which DatabaseException extends: the reason a judgment threw must not be wrapped again.
            rollbackBeside(connection, refused);
            throw refused;
        } catch (DataAccessException failure) {
            rollbackBeside(connection, failure);
            if (isNotAboutEncoding(failure)) {
                throw SqlErrors.map(failure, false);
            }
            throw new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, "The database cannot take UTF-8 text.", failure);
        }
        connection.rollback();
    }

    /**
     * Before the migrations: a database whose pages are too small for the keys of the tables is refused with what to do, before a script fails half way. Nothing is asked of a product
     * whose keys do not depend on the page size.
     *
     * @param connection the open JDBC connection to check
     * @param minimumPageBytes the page size a database whose product asks for one ({@link SqlDialect#pageSizeProbe}) must have at least: the longest keys of the schema
     *     need it
     * @throws DatabaseException DB_PAGE_SIZE_TOO_SMALL
     * @throws SQLException when metadata inspection or rollback fails
     */
    public static void verifyPageSize(Connection connection, int minimumPageBytes) throws SQLException {
        Optional<String> probe = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).dialect().pageSizeProbe();
        if (probe.isEmpty()) {
            return;
        }
        int bytes;
        try {
            bytes = checkClient(connection).sql(probe.get()).query((row, _) -> row.getInt(1)).single();
        } catch (DataAccessException failure) {
            rollbackBeside(connection, failure);
            throw SqlErrors.map(failure, false);
        }
        connection.rollback();
        if (bytes < minimumPageBytes) {
            throw new DatabaseException(DatabaseFailure.DB_PAGE_SIZE_TOO_SMALL, "The database's page size is " + bytes + " bytes and the schema needs " + minimumPageBytes
                    + ": create a new database with pages of at least that size (for Db2, CREATE DATABASE <name> PAGESIZE " + minimumPageBytes / 1024 + " K). The page size of an existing database cannot be changed. "
                    + "Nothing was applied.");
        }
    }

    /**
     * Spring's classes of a failure that says nothing about the text: a transient one (a statement timeout or a cancel, a lock, a connection that broke and may work again), a
     * resource failure (the connection is gone, the database is full) and a recoverable one. {@code QueryTimeoutException} is among the transient ones. The other failures of the probe (the
     * statement that the database refuses, a value it cannot store) are the database refusing the text. Not decided by SQLSTATE class 22: MySQL refuses a character it cannot hold with
     * HY000 (1366).
     */
    private static boolean isNotAboutEncoding(DataAccessException failure) {
        return failure instanceof TransientDataAccessException || failure instanceof DataAccessResourceFailureException || failure instanceof RecoverableDataAccessException;
    }

    /** Ends the check's transaction after a failure; a rollback that fails too (the connection is gone) is added to the failure, which stays the reason. */
    private static void rollbackBeside(Connection connection, Exception failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailed) {
            failure.addSuppressed(rollbackFailed);
        }
    }

    /** What the database answered to the probe: the characters it counts in the text and the text it gives back. */
    record EncodingProbe(int characters, String value) {
    }

    /**
     * Both must be the text's own: a count of bytes is a database that does not read UTF-8, and another value (such as {@code ?} for the emoji) is a type whose code page has no such
     * text. The count is not judged where {@link SqlDialect#countsCodePoints} is false.
     */
    static void judgeEncoding(EncodingProbe answer, boolean countsCodePoints) {
        int expected = ENCODING_PROBE.codePointCount(0, ENCODING_PROBE.length());
        if (countsCodePoints && answer.characters() != expected) {
            throw new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, "The database does not read UTF-8 text: " + expected + " characters count as " + answer.characters() + ".");
        }
        if (!ENCODING_PROBE.equals(answer.value())) {
            throw new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, "The database's character type does not keep UTF-8 text: it gives back '" + answer.value() + "'.");
        }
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
            throw new DatabaseException(DatabaseFailure.DB_ENCODING_MISMATCH, "The database's default character set is " + answer.schemaSet() + " and the server's is " + answer.serverSet()
                    + "; both must be utf8mb4, which holds every character.");
        }
    }

    /** A client over the one connection the start-up check opened (it stays open, auto-commit off): Spring runs the statement and reads the row. */
    static JdbcClient checkClient(Connection connection) {
        return JdbcClient.create(new SingleConnectionDataSource(connection, true));
    }
}
