// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.function.Function;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.springframework.transaction.annotation.Isolation;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.test.TestPrivateStorage;

/**
 * The one database pool of a test JVM: a shared resource is one, and everyone borrows from it. A test account may be limited in the connections it holds at once (the pool is
 * sized for {@link #ACCOUNT_CONNECTION_LIMIT}); a pool per test class, a second pool inside a class and a connection opened outside any pool each take a share of it. So every
 * test of the JVM borrows from this pool: {@link TestDatabase#connect()}, {@link TestDatabase#clearData()}, {@link TestDatabase#reset()}, the Spring contexts of the tests and
 * the stores.
 *
 * <p>The pool and the driver's class loader live as long as the JVM: made on first use with the product's own factory and closed by a shutdown hook. They are not values of the
 * JUnit root store, because one JVM may run the engine many times (a mutation run starts it once for every mutant) while Spring's cache of test contexts lives as long as the
 * JVM: a context made in one run keeps the pool it was given, which therefore must not end with that run. The copies of the database belong to one run of the engine and are a
 * value of its root store ({@link ExtensionContext#getRoot()}), which drops them when the run ends. The extension is found by the engine by itself ({@code META-INF/services},
 * when the build sets {@code junit.jupiter.extensions.autodetection.enabled}); it only remembers the root context and makes nothing, so a run that never touches the database
 * never connects.
 *
 * <p>Its size is {@link #POOL_SIZE}, fixed, and checked against the account's limit the moment the pool is made: a size that leaves no room fails the run at once, not
 * when the limit is hit by chance.
 *
 * <p>The pool is handed out as a {@link DataSource}, which a borrower cannot close: this class owns it and closes it, and a test that closed it would break every test after
 * it. What the tests read of the pool itself (its size, the connections in use) is asked of this class, which keeps the pool's own type to itself.
 */
public final class TestDatabaseExtension implements BeforeAllCallback {
    /**
     * The smallest connection limit (CONNECTION LIMIT of the role, which the database's administrator sets and this build never changes) the pool is sized for: the
     * pool and the reserved connections stay below it. An account with a smaller limit fails the run at once ({@link #verify} reads the real value from the server);
     * an account with a larger limit, or none, only leaves the pool room it does not use.
     */
    public static final int ACCOUNT_CONNECTION_LIMIT = 10;
    /**
     * The connections a run needs besides the pool: the connection a migration or a start-up check opens by itself (one at a time, the product's own code
     * opens it) and a pool of two connections that a test of the product's lifecycle makes for itself. The pool and these must fit the limit.
     */
    public static final int RESERVED_CONNECTIONS = 3;
    /**
     * Six backends: the cases that race eight to sixteen callers wait for a connection (the pool's connection timeout; a transaction of a
     * test is short) instead of holding one each.
     */
    public static final int POOL_SIZE = ACCOUNT_CONNECTION_LIMIT - RESERVED_CONNECTIONS - 1;
    private static final Namespace NAMESPACE = Namespace.create(TestDatabaseExtension.class);
    private static final String CLONES = "clones";
    private static volatile @Nullable ExtensionContext root;
    private static @Nullable HikariDataSource pool;
    private static @Nullable JdbcDrivers drivers;

    /** The engine instantiates the extension; it holds nothing of its own. */
    public TestDatabaseExtension() {
    }

    @Override
    public void beforeAll(ExtensionContext context) {
        root = context.getRoot();
    }

    /** Whether this JVM runs tests: the engine has told this extension of a test class. A JVM a test starts (a child process) does not. */
    static boolean inTestRun() {
        return root != null;
    }

    /**
     * The pool of this JVM, made on the first call, to borrow from and never to close. A call before any test class has started is a failure: only a test run has a pool.
     *
     * @return the shared test {@link DataSource}
     */
    public static DataSource pool() {
        return hikari();
    }

    /** The most connections the pool holds. */
    static int poolSize() {
        return lent(HikariDataSource::getMaximumPoolSize);
    }

    /** Replaces the pool's connections with new ones ({@link TestDatabase#renewConnections}). */
    static void renewConnections() throws SQLException {
        TestDatabase.renewConnections(hikari());
    }

    /** What {@code read} reads of the pool, which is lent to it for the call and stays this class's. */
    private static <T> T lent(Function<HikariDataSource, T> read) {
        return read.apply(hikari());
    }

    /** The copies of the migrated database this run of the engine uses, made on the first call and dropped by the root store when the run ends. */
    static TestDatabase.Clones clones() {
        ExtensionContext current = root;
        if (current == null) {
            throw new IllegalStateException("TestDatabaseExtension has not started.");
        }
        return current.getStore(NAMESPACE).computeIfAbsent(CLONES, _ -> TestDatabase.Clones.make(dataSources()), TestDatabase.Clones.class);
    }

    private static synchronized HikariDataSource hikari() {
        if (root == null) {
            throw new IllegalStateException("The test database pool is asked for outside a test run: the extension TestDatabaseExtension has not seen a test class "
                    + "(META-INF/services/org.junit.jupiter.api.extension.Extension and junit.jupiter.extensions.autodetection.enabled=true).");
        }
        HikariDataSource current = pool;
        if (current == null) {
            current = make();
            pool = current;
        }
        return current;
    }

    /** The one {@link JdbcDrivers} of this JVM, and with its making the hook that ends what lives as long as the JVM: the pool, then the drivers it was made from. */
    private static synchronized JdbcDrivers drivers() {
        JdbcDrivers current = drivers;
        if (current == null) {
            current = TestDatabase.profile().newDrivers();
            drivers = current;
            Runtime.getRuntime().addShutdownHook(new Thread(TestDatabaseExtension::closeForTheJvm, "test-database-close"));
        }
        return current;
    }

    private static synchronized void closeForTheJvm() {
        JdbcDrivers currentDrivers = drivers;
        HikariDataSource currentPool = pool;
        try (var _ = currentDrivers) {
            if (currentPool != null) {
                currentPool.close();
            }
        }
    }

    /**
     * The product's way to a connection, over the one {@link JdbcDrivers} of this JVM: the user's driver jar is read by one class loader.
     *
     * @return shared {@link DataSourceFactory} with {@link Isolation#READ_COMMITTED}
     */
    public static DataSourceFactory dataSources() {
        return dataSources(Isolation.READ_COMMITTED);
    }

    /**
     * The same, configured with {@code isolation}.
     *
     * @param isolation transaction isolation level for pools created by the returned factory
     * @return {@link DataSourceFactory} configured with {@code isolation}
     */
    public static DataSourceFactory dataSources(Isolation isolation) {
        if (root == null) {
            throw new IllegalStateException("The test data sources are asked for outside a test run: the extension TestDatabaseExtension has not seen a test class.");
        }
        return TestDatabase.profile().dataSources(drivers(), isolation, new TestPrivateStorage());
    }

    private static HikariDataSource make() {
        // The fixtures of the tests write on the pool outside a transaction, and an empty text is NULL on every product of a run: both are options of this pool.
        HikariDataSource made = dataSources().create(TestDatabase.config(POOL_SIZE),
                DataSourceFactory.PoolOptions.defaults().withAutoCommit(true).withEmptyTextAsNull(true));
        try {
            verify(made);
        } catch (SQLException | RuntimeException failure) {
            made.close();
            throw new IllegalStateException("The test database pool does not fit the account's connection limit: " + failure.getMessage(), failure);
        }
        return made;
    }

    /**
     * The pool and the reserved connections must stay under the limit the server states for the account and for the database; a limit of none ({@code -1}) is no
     * limit. A limit that is below what the pool needs is a reason to give the account more connections, not to run on.
     */
    private static void verify(HikariDataSource made) throws SQLException {
        // The limits are read from PostgreSQL's catalogs; the test servers of the other products state none for their account.
        if (TestDatabase.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
        long limit = connectionLimit(made);
        if (limit > 0 && POOL_SIZE + RESERVED_CONNECTIONS >= limit) {
            throw new IllegalStateException("a pool of " + POOL_SIZE + " and " + RESERVED_CONNECTIONS + " reserved connections do not stay below the limit of " + limit);
        }
    }

    /**
     * The smallest limit the server states for the current account and database, or -1 when none has one: PostgreSQL's {@code rolconnlimit} and {@code datconnlimit}.
     */
    static long connectionLimit(DataSource source) throws SQLException {
        String sql = "SELECT (SELECT rolconnlimit FROM pg_roles WHERE rolname = current_user), (SELECT datconnlimit FROM pg_database WHERE datname = current_database())";
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            long smallest = -1;
            for (int column = 1; column <= 2; column++) {
                long limit = rows.getLong(column);
                if (limit > 0 && (smallest < 0 || limit < smallest)) {
                    smallest = limit;
                }
            }
            return smallest;
        }
    }
}
