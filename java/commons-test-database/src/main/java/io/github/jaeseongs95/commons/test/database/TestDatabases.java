// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.database.jdbc.RemoteConfigProvider;
import io.github.jaeseongs95.commons.test.TestPrivateStorage;

/**
 * The databases of the tests of one JVM: every {@link DatabaseLease} is one database that its test alone reads and writes.
 *
 * <p>On PostgreSQL, with an account that may make databases, a lease is a copy of a migrated template ({@code CREATE DATABASE ... TEMPLATE}); the template is built once, reused by
 * later runs where the profile has a {@linkplain TestDatabaseProfile#schemaFingerprint fingerprint}, and leases run side by side. Otherwise the configured database is leased to
 * one test at a time, across JVMs, and emptied and migrated anew for each. Who owns a database is judged by locks held while it is leased, never by its age.
 *
 * <p>A test that cannot have its database fails: a missing setting or an unreachable server is an error, never a skipped test.
 *
 * <p>The connections all leases of the JVM hold together are counted: {@code <prefix>.connections} is their limit (by default on PostgreSQL the account's and the database's
 * connection limit, else none). A lease waits until its connections are free.
 */
public final class TestDatabases implements AutoCloseable {
    /** A schema name that is written into statements. */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");
    /** The connections of a lease besides its pools: the one holding its locks, the observer and one that a pool check or a migration opens. */
    private static final int BESIDE_THE_POOLS = 3;
    /** Connections of the account kept free of leases, for the sweep and the check of the account. */
    private static final int KEPT_FREE = 2;
    private static final long EXTRA_POOL_WAIT_SECONDS = 60;

    private final TestDatabaseProfile profile;
    private final TestDatabaseSettings settings;
    private final @Untainted String schema;
    private final JdbcDrivers drivers;
    private final ConfiguredDataSources factory;
    private final Set<Lease> open = new LinkedHashSet<>();
    private boolean closed;
    private @Nullable PostgresClones clones;
    private @Nullable ExclusiveDatabase exclusive;
    private @Nullable Semaphore connections;
    private int connectionLimit;

    /**
     * The databases of {@code settings}; nothing is connected until the first lease.
     *
     * @param profile what the product says about its database
     * @param settings the database the person running the tests names
     */
    public TestDatabases(TestDatabaseProfile profile, TestDatabaseSettings settings) {
        this.profile = profile;
        this.settings = settings;
        this.schema = requireName(profile.schema());
        this.drivers = profile.newDrivers();
        this.factory = new ConfiguredDataSources(drivers, new TestPrivateStorage(), profile.dataSources(Isolation.READ_COMMITTED));
    }

    private static @Untainted String requireName(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalStateException("A schema name of the test database profile has lower-case letters, digits and underscores, not: " + name);
        }
        return name;
    }

    /** Made when it is first asked for: a test without a database has no settings of one. */
    private static final class Shared {
        private static final TestDatabases DATABASES = make();

        private static TestDatabases make() {
            List<TestDatabaseProfile> found = ServiceLoader.load(TestDatabaseProfile.class).stream().map(ServiceLoader.Provider::get).toList();
            if (found.size() != 1) {
                throw new IllegalStateException("The tests on a database need exactly one " + TestDatabaseProfile.class.getName() + " in META-INF/services; found " + found.size());
            }
            TestDatabases databases = new TestDatabases(found.getFirst(), TestDatabaseSettings.from(found.getFirst()));
            Runtime.getRuntime().addShutdownHook(new Thread(databases::close, "test-databases-close"));
            return databases;
        }
    }

    /**
     * The databases of this JVM: the one profile of the class path and the settings of the system properties and environment. Closed when the JVM ends.
     *
     * @return the shared instance; do not close it
     */
    public static TestDatabases shared() {
        return Shared.DATABASES;
    }

    /**
     * A database with all migrations of the product applied.
     *
     * @return the lease; close it to give the database back
     */
    public DatabaseLease newDatabase() {
        return lease(false, OptionalInt.empty());
    }

    /**
     * A database with the migrations up to {@code version} applied, as an earlier release left it: for the tests of an upgrade.
     *
     * @param version the last version applied, below the newest
     * @return the lease
     * @throws IllegalStateException if the profile cannot stop after a version
     * @throws IllegalArgumentException if {@code version} is not between 1 and the newest version exclusive
     */
    public DatabaseLease newDatabaseAt(int version) {
        int newest = profile.newestVersion().orElseThrow(() -> new IllegalStateException("the profile cannot migrate up to a version"));
        if (version < 1 || version >= newest) {
            throw new IllegalArgumentException("a version between 1 and " + (newest - 1) + " can be asked for: " + version);
        }
        return lease(false, OptionalInt.of(version));
    }

    /**
     * A database without any table: for the tests of the migrations themselves.
     *
     * @return the lease
     */
    public DatabaseLease newEmptyDatabase() {
        return lease(true, OptionalInt.empty());
    }

    private DatabaseLease lease(boolean empty, OptionalInt upTo) {
        PostgresClones copies = prepare();
        int reserved = BESIDE_THE_POOLS + profile.poolSize() + (settings.applicationUser().isPresent() ? profile.appPoolSize() : 0);
        AutoCloseable permits = reserve(reserved);
        boolean leased = false;
        try {
            Lease lease = copies != null ? copies.lease(empty, upTo) : exclusive().lease(empty, upTo);
            lease.closedAtTheEnd(permits);
            leased = true;
            synchronized (this) {
                open.add(lease);
            }
            return lease;
        } catch (SQLException failure) {
            throw new IllegalStateException("the test database could not be leased: " + failure.getMessage(), failure);
        } finally {
            if (!leased) {
                Closing.runAll(List.of(permits));
            }
        }
    }

    /** Decides once how leases are made, and drops what dead JVMs left behind. Null when the database cannot be copied. */
    private synchronized @Nullable PostgresClones prepare() {
        if (closed) {
            throw new IllegalStateException("the test databases are closed");
        }
        if (clones != null || exclusive != null) {
            return clones;
        }
        try {
            var base = settings.baseDatabase();
            if (DatabaseProduct.ofJdbcUrl(settings.url()) == DatabaseProduct.POSTGRESQL && base.isPresent()) {
                PostgresClones made = new PostgresClones(this, base.get());
                if (made.mayCreate()) {
                    made.sweep();
                    clones = made;
                    return made;
                }
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("the test database could not be prepared: " + failure.getMessage(), failure);
        }
        exclusive = new ExclusiveDatabase(this);
        return null;
    }

    private synchronized ExclusiveDatabase exclusive() {
        ExclusiveDatabase current = exclusive;
        if (current == null) {
            throw new IllegalStateException("the test databases are copies");
        }
        return current;
    }

    /**
     * Drops the databases an earlier or another JVM left behind: only those nobody holds.
     *
     * @return the names of the dropped databases; empty where leases are not copies
     */
    public List<String> sweep() {
        PostgresClones copies = prepare();
        if (copies == null) {
            return List.of();
        }
        try {
            return copies.sweep();
        } catch (SQLException failure) {
            throw new IllegalStateException("the test databases of earlier runs could not be swept: " + failure.getMessage(), failure);
        }
    }

    /** Closes the leases that are still open, then the drivers. Closing twice does nothing. */
    @Override
    public void close() {
        List<AutoCloseable> steps = new ArrayList<>();
        PostgresClones copies;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            open.forEach(lease -> steps.add(lease));
            copies = clones;
        }
        if (copies != null) {
            steps.add(copies);
        }
        steps.add(drivers);
        Closing.runAll(steps);
    }

    synchronized void forget(Lease lease) {
        open.remove(lease);
    }

    /** Takes {@code count} connections of the budget of the JVM; closing what is returned gives them back. */
    AutoCloseable reserve(int count) {
        Semaphore budget = budget();
        if (count > connectionLimit) {
            throw new IllegalStateException("a test database needs " + count + " connections and the limit is " + connectionLimit + ": give the account more, or "
                    + profile.propertyPrefix() + ".connections");
        }
        try {
            if (!budget.tryAcquire(count, EXTRA_POOL_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException(count + " connections did not become free within " + EXTRA_POOL_WAIT_SECONDS + " s of a limit of " + connectionLimit);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for connections", interrupted);
        }
        return () -> budget.release(count);
    }

    private synchronized Semaphore budget() {
        Semaphore current = connections;
        if (current == null) {
            connectionLimit = TestDatabaseSettings.optional(profile.propertyPrefix() + ".connections", profile.environmentPrefix() + "_CONNECTIONS", System::getProperty, System::getenv)
                    .map(Integer::parseInt).orElseGet(this::accountLimit);
            current = new Semaphore(connectionLimit, true);
            connections = current;
        }
        return current;
    }

    /** PostgreSQL states the limits of the account and of the database ({@code -1} for none); the other test servers state none for their account. */
    private int accountLimit() {
        if (DatabaseProduct.ofJdbcUrl(settings.url()) != DatabaseProduct.POSTGRESQL) {
            return Integer.MAX_VALUE;
        }
        String sql = "SELECT (SELECT rolconnlimit FROM pg_roles WHERE rolname = current_user), (SELECT datconnlimit FROM pg_database WHERE datname = current_database())";
        try (Connection connection = factory.direct(config(settings.url(), 1)).getConnection(); Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery(sql)) {
            SessionLock.requireRow(row);
            int smallest = Integer.MAX_VALUE;
            for (int column = 1; column <= 2; column++) {
                int limit = row.getInt(column);
                if (limit > 0 && limit - KEPT_FREE < smallest) {
                    smallest = limit - KEPT_FREE;
                }
            }
            return smallest;
        } catch (SQLException failure) {
            throw new IllegalStateException("the connection limit of the test account could not be read: " + failure.getMessage(), failure);
        }
    }

    TestDatabaseProfile profile() {
        return profile;
    }

    TestDatabaseSettings settings() {
        return settings;
    }

    @Untainted String schema() {
        return schema;
    }

    ConfiguredDataSources factory() {
        return factory;
    }

    /** The settings a product connects with: the account of the settings, loopback plain text. */
    DatabaseConnectionConfig config(String url, int poolSize) {
        return new RemoteConfigProvider(url, settings.user(), settings.passwordFile(), settings.driverPath(), poolSize, null, Set.of()).provide();
    }

    DatabaseConnectionConfig applicationConfig(String url) {
        String user = settings.applicationUser().orElseThrow(() -> new IllegalStateException("the settings name no application account"));
        return new RemoteConfigProvider(url, user, settings.applicationPasswordFile().orElseThrow(), settings.driverPath(), profile.appPoolSize(), null, Set.of()).provide();
    }
}
