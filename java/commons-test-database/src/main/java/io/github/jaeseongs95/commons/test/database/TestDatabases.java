// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.database.DatabaseException;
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
 * later runs where the profile has a {@linkplain TestDatabaseProfile#schemaFingerprint fingerprint}, and leases run side by side. On MariaDB, MySQL and SQL Server a profile that
 * {@linkplain TestDatabaseProfile#leasesNewDatabases leases new databases} gets one made for each lease, with an account that may make them. Otherwise the configured database is leased to
 * one test at a time, across JVMs, and emptied and migrated anew for each. An H2 memory database has no server: every lease is a database of its own inside this JVM, named after
 * the one of the settings, and it is gone when the lease is closed. Who owns a database is judged by locks held while it is leased, never by its age.
 *
 * <p>A test that cannot have its database fails: a missing setting or an unreachable server is an error, never a skipped test.
 *
 * <p>The connections all leases of the JVM hold together are counted for each account on its own: on PostgreSQL by the connection limit of the account, and for a lease on the
 * configured database itself by that database's limit too. {@code <prefix>.connections} replaces the limit of the account that owns the schema. A lease waits until its
 * connections are free.
 */
public final class TestDatabases implements AutoCloseable {
    /** A schema name that is written into statements. */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");
    /** The connections of a lease besides its pools: the one holding its locks, the observer and one that a pool check or a migration opens. */
    private static final int BESIDE_THE_POOLS = 3;
    private static final long EXTRA_POOL_WAIT_SECONDS = 60;

    private final TestDatabaseProfile profile;
    private final TestDatabaseSettings settings;
    private final @Untainted String schema;
    private final JdbcDrivers drivers;
    private final ConfiguredDataSources factory;
    private final boolean mayCopy;
    private final @Nullable ConnectionLimits givenLimits;
    private final Set<Lease> open = new LinkedHashSet<>();
    private final CountDownLatch ended = new CountDownLatch(1);
    /** The leases that are being made. */
    private int making;
    private boolean closed;
    private @Nullable PostgresClones clones;
    private @Nullable ExclusiveDatabase exclusive;
    private @Nullable MemoryDatabases memory;
    private @Nullable OwnDatabases own;
    private @Nullable Budgets budgets;

    /**
     * The databases of {@code settings}; nothing is connected until the first lease.
     *
     * @param profile what the product says about its database
     * @param settings the database the person running the tests names
     */
    public TestDatabases(TestDatabaseProfile profile, TestDatabaseSettings settings) {
        this(profile, settings, true, null);
    }

    /** For this module's own tests: {@code mayCopy} false leases the configured database as on a server that cannot copy, and {@code limits} replaces what the server states. */
    TestDatabases(TestDatabaseProfile profile, TestDatabaseSettings settings, boolean mayCopy, @Nullable ConnectionLimits limits) {
        this.profile = profile;
        this.settings = settings;
        this.mayCopy = mayCopy;
        this.givenLimits = limits;
        this.schema = requireName(profile.schema());
        this.drivers = profile.newDrivers();
        this.factory = factory(Isolation.READ_COMMITTED);
    }

    /** The profile's data sources with the transactions at {@code isolation}. */
    ConfiguredDataSources factory(Isolation isolation) {
        return new ConfiguredDataSources(drivers, new TestPrivateStorage(), profile.dataSources(isolation), profile.driverProperties());
    }

    private static @Untainted String requireName(@Untainted String name) {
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

    /** The product of the database of {@link #shared()}. */
    static DatabaseProduct sharedProduct() {
        return DatabaseProduct.ofJdbcUrl(Shared.DATABASES.settings.url());
    }

    /** A lease of {@link #shared()}, whose databases stay open until the JVM ends. */
    static DatabaseLease newSharedDatabase() {
        return Shared.DATABASES.newDatabase();
    }

    /** Applies the product's migrations to the database of {@code config}: all of them, or up to {@code upTo}. */
    void migrate(DatabaseConnectionConfig config, @Nullable Integer upTo) throws SQLException {
        if (upTo == null) {
            profile.migrate(factory, config);
        } else {
            profile.migrate(factory, config, upTo);
        }
    }

    /**
     * A database with all migrations of the product applied.
     *
     * @return the lease; close it to give the database back
     */
    public DatabaseLease newDatabase() {
        return lease(copies -> make(copies, false, null));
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
        return lease(copies -> make(copies, false, version));
    }

    /**
     * A database without any table: for the tests of the migrations themselves.
     *
     * @return the lease
     */
    public DatabaseLease newEmptyDatabase() {
        return lease(copies -> make(copies, true, null));
    }

    /**
     * A copy of the database of {@code source} as it is now, rows included: for tests that fill a database once and then each write into a copy of their own. The server copies
     * only a database that nothing is connected to, so call {@link DatabaseLease#closePools()} on the source, and close a connection of your own to it, after filling it.
     *
     * @param source an open lease of these databases whose pools are all closed
     * @return the lease of the copy
     * @throws IllegalStateException if the leases are not copies (the database is leased exclusively), or the source is closed or has a pool or connection open
     * @throws IllegalArgumentException if the source is not a lease of these databases
     */
    public DatabaseLease copyOf(DatabaseLease source) {
        Lease origin = ownLease(source);
        return lease(copies -> {
            PostgresClones copying = copying(copies);
            return reserved(() -> origin.copiedBy(copying));
        });
    }

    /**
     * A copy of the database of {@code source} as it is now under a name of the caller, which is not a database of the tests: nothing drops it, neither the end of the JVM
     * nor a sweep. For a person who wants the rows of a filled database in a database to work with. The accounts that may connect are those of any copy. As for
     * {@link #copyOf}, nothing may be connected to the source.
     *
     * @param source an open lease of these databases whose pools are all closed
     * @param name the name of the new database: letters, digits and underscores, at most 63, and not one of the shapes a sweep drops
     * @throws IllegalStateException if the leases are not copies, the source is closed or has a pool or connection open, or the server refuses the database (one of that name
     *     exists: it is left as it is)
     * @throws IllegalArgumentException if the source is not a lease of these databases, or the name is refused
     */
    public void keepCopy(DatabaseLease source, String name) {
        Lease origin = ownLease(source);
        Objects.requireNonNull(name, "name");
        begin();
        try {
            // The connection that makes the copy is one the source's reservation holds: its pools are closed.
            origin.keptBy(copying(prepare()), name);
        } catch (SQLException | DatabaseException failure) {
            throw new IllegalStateException("the copy " + name + " could not be kept: " + target(settings.url(), false) + ": " + failure.getMessage(), failure);
        } finally {
            end();
        }
    }

    /**
     * A lease on a copy of a database that is named: one that {@link #keepCopy} left, or one that was restored outside of these databases, such as from a dump. The database of
     * the name is neither dropped nor changed, and every lease is a copy of its own. The account of the settings has to be allowed to copy it (it owns it, or is a superuser),
     * and nothing may be connected to it while it is copied.
     *
     * @param name the database to copy: a name that {@link #keepCopy} takes
     * @return the lease of the copy
     * @throws IllegalStateException if the leases are not copies, or the server refuses the copy: there is no database of that name, or something is connected to it (the
     *     message names it)
     * @throws IllegalArgumentException if the name is refused
     */
    public DatabaseLease copyOfKept(String name) {
        PostgresClones.requireKeptName(Objects.requireNonNull(name, "name"));
        return lease(copies -> {
            PostgresClones copying = copying(copies);
            return reserved(() -> copying.copyOf(name));
        });
    }

    private Lease ownLease(DatabaseLease source) {
        Objects.requireNonNull(source, "source");
        if (!(source instanceof Lease origin) || !origin.isOf(this)) {
            throw new IllegalArgumentException("only a lease of these test databases can be copied");
        }
        return origin;
    }

    private PostgresClones copying(@Nullable PostgresClones copies) {
        if (copies == null) {
            throw new IllegalStateException("a database can be copied only where the server copies one: PostgreSQL, for an account that may make databases ("
                    + target(settings.url(), false) + ")");
        }
        return copies;
    }

    /** How a lease is made, with the copies of the server or, where there are none, exclusively. */
    private interface Making {
        Lease make(@Nullable PostgresClones copies) throws SQLException;
    }

    private interface Copying {
        Lease copy() throws SQLException;
    }

    private Lease make(@Nullable PostgresClones copies, boolean empty, @Nullable Integer upTo) throws SQLException {
        if (copies != null) {
            return reserved(() -> copies.lease(empty, upTo));
        }
        OwnDatabases beside = own();
        if (beside != null) {
            return reserved(() -> beside.lease(empty, upTo));
        }
        MemoryDatabases inThisJvm = memory();
        // The exclusive database reserves its connections itself, once it has the database: a test that waits for it holds none.
        return inThisJvm == null ? exclusive().lease(empty, upTo) : reserved(() -> inThisJvm.lease(empty, upTo));
    }

    /** A copy with its connections reserved before it is made: making it uses them. */
    private Lease reserved(Copying copying) throws SQLException {
        AutoCloseable permits = reserveForLease();
        boolean made = false;
        try {
            Lease lease = copying.copy();
            lease.returnsAtTheEnd(permits);
            made = true;
            return lease;
        } finally {
            if (!made) {
                Closing.runAll(List.of(permits));
            }
        }
    }

    private DatabaseLease lease(Making making) {
        begin();
        try {
            Lease lease = making.make(prepare());
            synchronized (this) {
                if (!closed) {
                    open.add(lease);
                    return lease;
                }
            }
            IllegalStateException refused = new IllegalStateException("the test databases are closed");
            try {
                lease.close();
            } catch (RuntimeException notClosed) {
                refused.addSuppressed(notClosed);
            }
            throw refused;
        } catch (SQLException | DatabaseException failure) {
            throw new IllegalStateException("the test database could not be leased: " + target(settings.url(), false) + ": " + failure.getMessage(), failure);
        } finally {
            end();
        }
    }

    private synchronized void begin() {
        if (closed) {
            throw new IllegalStateException("the test databases are closed");
        }
        making++;
    }

    private synchronized void end() {
        making--;
        notifyAll();
    }

    /** Decides once how leases are made, and drops what dead JVMs left behind. Null when the database cannot be copied. */
    private synchronized @Nullable PostgresClones prepare() {
        if (clones != null || exclusive != null || memory != null || own != null) {
            return clones;
        }
        if (TestDatabaseSettings.isMemory(settings.url())) {
            memory = new MemoryDatabases(this);
            return null;
        }
        try {
            var base = settings.baseDatabase();
            if (mayCopy && DatabaseProduct.ofJdbcUrl(settings.url()) == DatabaseProduct.POSTGRESQL && base.isPresent()) {
                PostgresClones made = new PostgresClones(this, base.get());
                if (made.mayCreate()) {
                    made.sweep();
                    clones = made;
                    return made;
                }
            }
        } catch (SQLException | DatabaseException failure) {
            throw new IllegalStateException("the test database could not be prepared: " + target(settings.url(), false) + ": " + failure.getMessage(), failure);
        }
        if (mayCopy) {
            own = OwnDatabases.of(this);
        }
        if (own == null) {
            exclusive = new ExclusiveDatabase(this);
        }
        return null;
    }

    private synchronized @Nullable MemoryDatabases memory() {
        return memory;
    }

    private synchronized @Nullable OwnDatabases own() {
        return own;
    }

    /** The session that holds the lock of the exclusive lease, or 0: for this module's tests. */
    synchronized long holdingSession() {
        ExclusiveDatabase current = exclusive;
        return current == null ? 0 : current.session();
    }

    private synchronized ExclusiveDatabase exclusive() {
        ExclusiveDatabase current = exclusive;
        if (current == null) {
            throw new IllegalStateException("the test databases are copies");
        }
        return current;
    }

    /** The tests that wait for the exclusive database. */
    synchronized int waitingForTheDatabase() {
        ExclusiveDatabase current = exclusive;
        return current == null ? 0 : current.waiting();
    }

    /**
     * Drops the databases an earlier or another JVM left behind: only those nobody holds. One that cannot be dropped is logged and stays.
     *
     * @return the names of the dropped databases; empty where leases are not copies
     */
    public List<String> sweep() {
        begin();
        try {
            return sweep(prepare());
        } catch (SQLException failure) {
            throw new IllegalStateException("the test databases of earlier runs could not be swept: " + target(settings.url(), false) + ": " + failure.getMessage(), failure);
        } finally {
            end();
        }
    }

    private static List<String> sweep(@Nullable PostgresClones copies) throws SQLException {
        return copies == null ? List.of() : copies.sweep();
    }

    /**
     * Closes the leases that are still open, and those that are being made, then the drivers. Closing twice does nothing; a call while another one closes returns when that one has
     * ended.
     */
    @Override
    public void close() {
        boolean first;
        synchronized (this) {
            first = !closed;
            closed = true;
        }
        if (!first) {
            Closing.await(ended);
            return;
        }
        try {
            Closing.runAll(List.of(this::closeLeases, this::closeCopies, drivers));
        } finally {
            ended.countDown();
        }
    }

    /** Until no lease is open and none is being made: one that is made may wait for what an open one holds. */
    private void closeLeases() {
        boolean interrupted = false;
        RuntimeException failed = null;
        while (true) {
            List<AutoCloseable> batch;
            synchronized (this) {
                while (open.isEmpty() && making > 0) {
                    try {
                        wait();
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
                if (open.isEmpty()) {
                    break;
                }
                batch = List.copyOf(open);
            }
            try {
                Closing.runAll(batch);
            } catch (RuntimeException failure) {
                if (failed == null) {
                    failed = failure;
                } else {
                    failed.addSuppressed(failure);
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (failed != null) {
            throw failed;
        }
    }

    private void closeCopies() throws SQLException {
        PostgresClones copies;
        synchronized (this) {
            copies = clones;
        }
        if (copies != null) {
            copies.close();
        }
    }

    synchronized void forget(Lease lease) {
        open.remove(lease);
        notifyAll();
    }

    /** One count of connections. */
    private record Budget(String of, int limit, Semaphore free) {
        Budget(String of, int limit) {
            this(of, limit, new Semaphore(limit, true));
        }
    }

    private record Budgets(Budget owner, Budget application, Budget database) {
    }

    /** The connections of the pools and locks of one lease. */
    AutoCloseable reserveForLease() {
        return reserve(BESIDE_THE_POOLS + profile.poolSize(), settings.applicationUser().isPresent() ? profile.appPoolSize() : 0);
    }

    /** Takes connections of the budgets of the JVM, always in the same order; closing what is returned gives them back. */
    AutoCloseable reserve(int owner, int application) {
        Budgets current = budgets();
        List<AutoCloseable> taken = new ArrayList<>();
        boolean all = false;
        try {
            taken.add(take(current.owner(), owner));
            taken.add(take(current.application(), application));
            taken.add(take(current.database(), owner + application));
            all = true;
        } finally {
            if (!all) {
                Closing.runAll(taken);
            }
        }
        return () -> Closing.runAll(taken);
    }

    private AutoCloseable take(Budget budget, int count) {
        if (count > budget.limit()) {
            throw new IllegalStateException("a test database needs " + count + " connections of " + budget.of() + " and the limit is " + budget.limit() + ": raise the limit"
                    + " of the server, or set " + profile.propertyPrefix() + ".connections for the account that owns the schema");
        }
        try {
            if (!budget.free().tryAcquire(count, EXTRA_POOL_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException(count + " connections of " + budget.of() + " did not become free within " + EXTRA_POOL_WAIT_SECONDS + " s of a limit of "
                        + budget.limit());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for connections", interrupted);
        }
        return () -> budget.free().release(count);
    }

    private synchronized Budgets budgets() {
        Budgets current = budgets;
        if (current == null) {
            ConnectionLimits limits = givenLimits != null ? givenLimits : statedLimits();
            current = new Budgets(new Budget("the account " + settings.user(), limits.owner()),
                    new Budget("the account " + settings.applicationUser().orElse("of the application"), limits.application()),
                    new Budget("the database " + TestDatabaseSettings.databaseName(settings.url()), limits.database()));
            budgets = current;
        }
        return current;
    }

    /** What the server states, and {@code <prefix>.connections} in its place for the account that owns the schema. */
    private ConnectionLimits statedLimits() {
        ConnectionLimits stated = accountLimits();
        return TestDatabaseSettings.optional(profile.propertyPrefix() + ".connections", profile.environmentPrefix() + "_CONNECTIONS", System::getProperty, System::getenv)
                .map(limit -> stated.withOwner(Integer.parseInt(limit))).orElse(stated);
    }

    /** PostgreSQL states the limits of the accounts and of the database ({@code -1} for none); the other test servers state none for their account. */
    private ConnectionLimits accountLimits() {
        var query = DatabaseProduct.ofJdbcUrl(settings.url()).dialect().connectionLimitQuery();
        if (query.isEmpty()) {
            return ConnectionLimits.none();
        }
        try (Connection connection = factory.direct(config(settings.url(), 1)).getConnection(); PreparedStatement statement = connection.prepareStatement(query.orElseThrow())) {
            statement.setString(1, settings.applicationUser().orElse(null));
            try (ResultSet row = statement.executeQuery()) {
                SessionLock.requireRow(row);
                int application = row.getInt(2);
                // No such account (or none named): it has no limit here; the grant of a lease says that it is missing.
                if (row.wasNull()) {
                    application = -1;
                }
                return ConnectionLimits.of(row.getInt(1), application, row.getInt(3), exclusive != null);
            }
        } catch (SQLException | DatabaseException failure) {
            throw new IllegalStateException("the connection limits of the test database could not be read: " + target(settings.url(), false) + ": " + failure.getMessage(),
                    failure);
        }
    }

    /** What a failure to connect is about: the account, the database and the settings that name them. Neither the URL nor a password is part of it. */
    String target(String url, boolean application) {
        String prefix = profile.propertyPrefix();
        String account = application ? settings.applicationUser().orElse("none") + " (" + prefix + ".applicationUser)" : settings.user() + " (" + prefix + ".user)";
        return "account " + account + " on the database " + TestDatabaseSettings.databaseName(url) + " (" + prefix + ".url)";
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
        if (TestDatabaseSettings.isMemory(url)) {
            throw new IllegalStateException("an H2 memory database has one account: it has no application account");
        }
        String user = settings.applicationUser().orElseThrow(() -> new IllegalStateException("the settings name no application account"));
        return new RemoteConfigProvider(url, user, settings.applicationPasswordFile().orElseThrow(), settings.driverPath(), profile.appPoolSize(), null, Set.of()).provide();
    }
}
