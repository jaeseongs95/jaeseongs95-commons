// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.metrics.IMetricsTracker;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;

/** The one {@link DatabaseLease} there is: pools over one URL, and the step that gives the database back. */
final class Lease implements DatabaseLease {
    private final TestDatabases databases;
    private final String url;
    private final AutoCloseable release;
    private final List<AutoCloseable> opened = new ArrayList<>();
    private final CountDownLatch ended = new CountDownLatch(1);
    /** The connections reserved for the lease itself, given back after the database. */
    private AutoCloseable permits = () -> { };
    /** The name of the database where it is a copy of its own. */
    private @Nullable String copy;
    private @Nullable HikariDataSource owner;
    private @Nullable HikariDataSource application;
    private @Nullable LockWaits lockWaits;
    private boolean closed;

    Lease(TestDatabases databases, String url, AutoCloseable release) {
        this.databases = databases;
        this.url = url;
        this.release = release;
    }

    /** Closes {@code resource} with the lease, before the database is given back. */
    synchronized <T extends AutoCloseable> T closedAtTheEnd(T resource) {
        requireOpen();
        opened.add(resource);
        return resource;
    }

    synchronized void returnsAtTheEnd(AutoCloseable reserved) {
        permits = reserved;
    }

    synchronized Lease copied(String name) {
        copy = name;
        return this;
    }

    boolean isOf(TestDatabases owning) {
        return databases == owning;
    }

    /** A copy of this database. The lease opens and closes nothing while the server copies it. */
    synchronized Lease copiedBy(PostgresClones copies) throws SQLException {
        return copies.copyOf(unconnected());
    }

    /** A copy of this database under a name of the caller, which nothing drops. */
    synchronized void keptBy(PostgresClones copies, String as) throws SQLException {
        copies.keepCopy(unconnected(), as);
    }

    /** The name of this copy, which the server can copy only while nothing is connected to it. */
    private String unconnected() {
        requireOpen();
        String name = copy;
        if (name == null || lockWaits != null || opened.stream().anyMatch(resource -> resource instanceof HikariDataSource pool && !pool.isClosed())) {
            throw new IllegalStateException("the source of a copy has an open pool or observing connection: call its closePools() first");
        }
        return name;
    }

    /** Under the lock of the lease, so that a close or a copy meanwhile finds every connection closed. */
    @Override
    public synchronized void closePools() {
        requireOpen();
        List<AutoCloseable> steps = new ArrayList<>(opened.reversed());
        opened.clear();
        owner = null;
        application = null;
        lockWaits = null;
        Closing.runAll(steps);
    }

    @Override
    public DatabaseConnectionConfig config() {
        return config(databases.profile().poolSize());
    }

    @Override
    public synchronized DatabaseConnectionConfig config(int poolSize) {
        requireOpen();
        return databases.config(url, poolSize);
    }

    @Override
    public DatabaseProduct product() {
        return DatabaseProduct.ofJdbcUrl(url);
    }

    @Override
    public synchronized ConfiguredDataSources dataSources() {
        requireOpen();
        return databases.factory();
    }

    @Override
    public synchronized ConfiguredDataSources dataSources(Isolation isolation) {
        requireOpen();
        return databases.factory(isolation);
    }

    @Override
    public synchronized DataSource owner() {
        requireOpen();
        HikariDataSource pool = owner;
        if (pool == null) {
            pool = closedAtTheEnd(pool(config(), List.of(), false));
            owner = pool;
        }
        return pool;
    }

    @Override
    public synchronized DataSource application() {
        requireOpen();
        HikariDataSource pool = application;
        if (pool == null) {
            pool = closedAtTheEnd(pool(databases.applicationConfig(url), List.of(), true));
            application = pool;
        }
        return pool;
    }

    @Override
    public HikariDataSource newPool(int size, List<String> initSql) {
        synchronized (this) {
            requireOpen();
        }
        // Outside the lock of the lease: the wait for free connections must not keep the lease from being closed, which frees some.
        AutoCloseable reserved = databases.reserve(size, 0);
        boolean kept = false;
        try {
            synchronized (this) {
                requireOpen();
                HikariDataSource made = closedAtTheEnd(pool(config(size), initSql, false));
                // HikariCP closes the tracker at the end of the pool's shutdown, whoever closes the pool: the connections are closed then.
                made.setMetricsTrackerFactory((_, _) -> new IMetricsTracker() {
                    @Override
                    public void close() {
                        Closing.runAll(List.of(reserved));
                    }
                });
                kept = true;
                return made;
            }
        } finally {
            if (!kept) {
                Closing.runAll(List.of(reserved));
            }
        }
    }

    /** The factory's pool, whose connections run the profile's statements and then {@code initSql}. */
    private HikariDataSource pool(DatabaseConnectionConfig config, List<String> initSql, boolean ofTheApplication) {
        DataSourceFactory.PoolOptions options = databases.profile().poolOptions();
        List<String> statements = Stream.of(options.connectionInitSql(), databases.profile().sessionInitStatements(), initSql).flatMap(List::stream).toList();
        try {
            return databases.factory().create(config, options.withConnectionInitSql(statements));
        } catch (RuntimeException failure) {
            throw new IllegalStateException("a pool of the test database could not be opened: " + databases.target(url, ofTheApplication) + ": " + failure.getMessage(), failure);
        }
    }

    @Override
    public synchronized LockWaits lockWaits() {
        requireOpen();
        LockWaits current = lockWaits;
        if (current == null) {
            try {
                SingleConnectionDataSource observer = new SingleConnectionDataSource(databases.factory().direct(config(1)).getConnection(), true);
                closedAtTheEnd(observer::destroy);
                current = LockWaits.observing(observer);
            } catch (SQLException | DatabaseException failure) {
                throw new IllegalStateException("the observing connection of the test database could not be opened: " + databases.target(url, false) + ": " + failure.getMessage(),
                        failure);
            }
            lockWaits = current;
        }
        return current;
    }

    @Override
    public ScarcePool leaving(int free) throws SQLException {
        return ScarcePool.leaving(owner(), databases.profile().poolSize(), free);
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("the test database lease is closed");
        }
    }

    /** A call while another thread closes the lease returns when that one has ended. */
    @Override
    public void close() {
        List<AutoCloseable> steps = null;
        synchronized (this) {
            if (!closed) {
                closed = true;
                // The pools first, then what gives the database back, and the reserved connections last.
                steps = new ArrayList<>(opened.reversed());
                opened.clear();
                steps.add(release);
                steps.add(permits);
            }
        }
        if (steps == null) {
            Closing.await(ended);
            return;
        }
        steps.add(() -> databases.forget(this));
        try {
            Closing.runAll(steps);
        } finally {
            ended.countDown();
        }
    }
}
