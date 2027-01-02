// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;

/** The one {@link DatabaseLease} there is: pools over one URL, and the step that gives the database back. */
final class Lease implements DatabaseLease {
    private final TestDatabases databases;
    private final String url;
    private final AutoCloseable release;
    private final List<AutoCloseable> opened = new ArrayList<>();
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
    public synchronized DataSource owner() {
        requireOpen();
        HikariDataSource pool = owner;
        if (pool == null) {
            pool = closedAtTheEnd(pool(config(), List.of()));
            owner = pool;
        }
        return pool;
    }

    @Override
    public synchronized DataSource application() {
        requireOpen();
        HikariDataSource pool = application;
        if (pool == null) {
            pool = closedAtTheEnd(pool(databases.applicationConfig(url), List.of()));
            application = pool;
        }
        return pool;
    }

    @Override
    public synchronized HikariDataSource newPool(int size, List<String> initSql) {
        requireOpen();
        closedAtTheEnd(databases.reserve(size));
        return closedAtTheEnd(pool(config(size), initSql));
    }

    /** The factory's pool; with statements for new connections, the same pool made anew over a source whose connections run them. */
    private HikariDataSource pool(DatabaseConnectionConfig config, List<String> initSql) {
        List<String> statements = Stream.concat(databases.profile().sessionInitStatements().stream(), initSql.stream()).toList();
        HikariDataSource made = databases.factory().create(config, databases.profile().poolOptions());
        if (statements.isEmpty()) {
            return made;
        }
        HikariConfig copy = new HikariConfig();
        DataSource source;
        try (made) {
            made.copyStateTo(copy);
            source = made.getDataSource();
        }
        copy.setDataSource(new Initialized(source, statements));
        return new HikariDataSource(copy);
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
            } catch (SQLException failure) {
                throw new IllegalStateException("the observing connection of the test database could not be opened: " + failure.getMessage(), failure);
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

    @Override
    public void close() {
        List<AutoCloseable> steps;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            // The pools first, then what gives the database back, and what was reserved last.
            steps = new ArrayList<>(opened.reversed());
            opened.clear();
        }
        steps.add(release);
        steps.add(() -> databases.forget(this));
        Closing.runAll(steps);
    }

    /** Connections that run statements when they are opened. */
    private static final class Initialized extends DelegatingDataSource {
        private final List<String> statements;

        Initialized(DataSource source, List<String> statements) {
            super(source);
            this.statements = statements;
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            try (Statement statement = connection.createStatement()) {
                for (String sql : statements) {
                    statement.execute(sql);
                }
                if (!connection.getAutoCommit()) {
                    connection.commit();
                }
            } catch (SQLException | RuntimeException failure) {
                try {
                    connection.close();
                } catch (SQLException notClosed) {
                    failure.addSuppressed(notClosed);
                }
                throw failure;
            }
            return connection;
        }
    }
}
