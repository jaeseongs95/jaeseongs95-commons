// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.nio.file.Path;
import java.sql.Driver;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.jdbc.datasource.SimpleDriverDataSource;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.crypto.PrivateStorage;

/**
 * The data sources of a {@link DatabaseConnectionConfig}: the user's driver at the config's path, the password of the config's file, and {@link DataSourceFactory}'s way from
 * there. The URL was checked by the config.
 */
public final class ConfiguredDataSources {
    private final JdbcDrivers drivers;
    private final PrivateStorage storages;
    private final DataSourceFactory factory;
    private final Map<String, String> driverProperties;

    /**
     * Creates the data sources of configured accounts.
     *
     * @param drivers the user-provided JDBC driver loader
     * @param storages the port of the storage of secrets, through which the password file is read
     * @param factory makes the data sources and pools
     */
    public ConfiguredDataSources(JdbcDrivers drivers, PrivateStorage storages, DataSourceFactory factory) {
        this(drivers, storages, factory, Map.of());
    }

    /**
     * The same with further properties of the driver for every connection, pooled or not. The library's own properties (those that keep row values out of error messages) and
     * the account of the configuration win over them.
     *
     * @param drivers the user-provided JDBC driver loader
     * @param storages the port of the storage of secrets, through which the password file is read
     * @param factory makes the data sources and pools
     * @param driverProperties the driver's own names and values; the application's own text, never built from input
     */
    public ConfiguredDataSources(JdbcDrivers drivers, PrivateStorage storages, DataSourceFactory factory, Map<String, String> driverProperties) {
        this.driverProperties = Map.copyOf(driverProperties);
        this.drivers = Objects.requireNonNull(drivers, "drivers");
        this.storages = Objects.requireNonNull(storages, "storages");
        this.factory = Objects.requireNonNull(factory, "factory");
    }

    /**
     * The checked pool of the account of {@code config}, as {@link DataSourceFactory#create}; a failed start-up check (the driver, the encoding, the login) is a
     * {@code DatabaseException}.
     *
     * @param config the verified database connection configuration
     * @param options pool tuning and connection options
     * @return the initialized connection pool
     * @throws NullPointerException if either argument is {@code null}
     */
    public HikariDataSource create(DatabaseConnectionConfig config, DataSourceFactory.PoolOptions options) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(options, "options");
        return connected(config, account -> factory.create(account.driver(), account.settings(), UrlCheck.none(), config.poolSize(), options));
    }

    /**
     * Connections of the account that no pool owns (the migrations and the account's own commands).
     *
     * @param config the verified database connection configuration
     * @return a direct, unpooled data source
     * @throws io.github.jaeseongs95.commons.database.DatabaseException DB_DRIVER_NOT_FOUND or DB_DRIVER_REJECTS_URL when the driver at the user's path cannot serve the URL,
     *     DB_CREDENTIAL_UNREADABLE for the password file
     */
    public SimpleDriverDataSource direct(DatabaseConnectionConfig config) {
        Objects.requireNonNull(config, "config");
        return connected(config, account -> factory.unpooled(account.driver(), account.settings(), UrlCheck.none()));
    }

    private record Account(Driver driver, ConnectionSettings settings) {
    }

    private <T> T connected(DatabaseConnectionConfig config, Function<Account, T> use) {
        Path driverPath = config.driverPath();
        Driver driver = driverPath == null ? JdbcDrivers.onClassPath(config.jdbcUrl()) : drivers.find(driverPath, config.jdbcUrl());
        // Only an H2 memory database has no password file (DatabaseConnectionConfig): its password is empty.
        Path passwordRef = config.ownerPasswordRef();
        if (passwordRef == null) {
            return use.apply(account(config, driver, () -> new char[0]));
        }
        SecretValue password = Credentials.read(passwordRef, storages);
        try {
            return use.apply(account(config, driver, password::reveal));
        } finally {
            password.destroy();
        }
    }

    private Account account(DatabaseConnectionConfig config, Driver driver, Supplier<char[]> password) {
        Properties extra = new Properties();
        extra.putAll(driverProperties);
        return new Account(driver, new ConnectionSettings(config.jdbcUrl(), config.ownerUser(), password, null, extra));
    }
}
