// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import io.github.jaeseongs95.commons.base.Timestamps;

/** The runner of the tests, over one connection of the test's own and a second one for the run lock. */
final class Migrators {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-01T10:00:00.123456789Z"), ZoneOffset.UTC);
    static final MigrationOptions OPTIONS = MigrationOptions.of("Example", new Timestamps(ChronoUnit.MICROS));

    private Migrators() {
    }

    static HistoryMigrator on(Connection connection) {
        return on(connection, OPTIONS);
    }

    static HistoryMigrator on(Connection connection, MigrationOptions options) {
        return over(sharing(connection), options);
    }

    static HistoryMigrator over(DataSource dataSource, MigrationOptions options) {
        return new HistoryMigrator(dataSource, new DataSourceTransactionManager(dataSource), CLOCK, options);
    }

    /** {@link #sharing(Connection, DataSource)} for an embedded H2, whose further connections are opened by the URL and user of the first one, with no password. */
    static DataSource sharing(Connection connection) {
        return sharing(connection, new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                return DriverManager.getConnection(connection.getMetaData().getURL(), connection.getMetaData().getUserName(), "");
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                return DriverManager.getConnection(connection.getMetaData().getURL(), username, password);
            }
        });
    }

    /**
     * A data source that gives {@code connection}, which closing it only gives back, and while it is out the connections of {@code others}: a run keeps the one and takes a second
     * for its lock.
     */
    static DataSource sharing(Connection connection, DataSource others) {
        AtomicBoolean lent = new AtomicBoolean();
        Connection kept = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "close" -> {
                    lent.set(false);
                    return null;
                }
                case "equals" -> {
                    return proxy == args[0];
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                default -> {
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                }
            }
        });
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                return lent.compareAndSet(false, true) ? kept : others.getConnection();
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                return others.getConnection(username, password);
            }
        };
    }

    /** What another server does at this moment: on a thread of its own, which is in no transaction of this one. */
    static <T> T elsewhere(Supplier<T> action) {
        return CompletableFuture.supplyAsync(action).join();
    }
}
