// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;

/**
 * What a product says about its own database to {@link TestDatabases}. A product implements it once, in its test sources or test fixtures. For {@link TestDatabases#shared()} it
 * names the class in {@code META-INF/services/io.github.jaeseongs95.commons.test.database.TestDatabaseProfile}; it is found by {@link java.util.ServiceLoader}, so the class is
 * public with a public constructor without arguments, and a class path has exactly one.
 */
public interface TestDatabaseProfile {
    /**
     * The start of the system properties of the connection, without the last dot: {@code <prefix>.url}, {@code .user}, {@code .passwordFile}, {@code .driverPath}, and optionally
     * {@code .applicationUser}, {@code .applicationPasswordFile} and {@code .connections} (the most connections the leases of one JVM hold together).
     *
     * @return system property prefix without a trailing dot
     */
    String propertyPrefix();

    /**
     * The start of the environment variables of the connection, without the last underscore: {@code <prefix>_URL}, {@code _USER}, {@code _PASSWORD_FILE}, {@code _DRIVER_PATH},
     * {@code _APPLICATION_USER}, {@code _APPLICATION_PASSWORD_FILE}, {@code _CONNECTIONS}.
     *
     * @return environment variable prefix without a trailing underscore
     */
    String environmentPrefix();

    /**
     * The schema of the product's tables, in lower case (letters, digits, underscores). A test may make more schemas named by this, {@code _} and a name.
     *
     * @return lower-case managed schema name
     */
    @Untainted String schema();

    /**
     * A new set of the JDBC drivers the user gives; the {@link TestDatabases} that asks for it closes it.
     *
     * @return newly created {@link JdbcDrivers} instance
     */
    JdbcDrivers newDrivers();

    /**
     * The product's data source factory, with the isolation of its transactions. {@link TestDatabases} reaches a configured account through it, over the drivers of
     * {@link #newDrivers}.
     *
     * @param isolation transaction isolation level for created pools
     * @return configured {@link DataSourceFactory}
     */
    DataSourceFactory dataSources(Isolation isolation);

    /**
     * Applies the product's pending migrations to the database of {@code config}.
     *
     * @param dataSources used to connect to the database
     * @param config target database connection configuration
     * @throws SQLException if applying migrations fails
     */
    void migrate(ConfiguredDataSources dataSources, DatabaseConnectionConfig config) throws SQLException;

    /**
     * The options of the pools a lease opens. Keep them those of the product: a test pool that differs from the product's pool hides defects. By default the factory's own (auto-commit
     * off, so a write outside a transaction is lost in a test as it is in the product).
     *
     * @return pool options
     */
    default DataSourceFactory.PoolOptions poolOptions() {
        return DataSourceFactory.PoolOptions.defaults();
    }

    /**
     * A text that changes whenever the schema that {@link #migrate} makes changes (the digest of the migration files). With one, the migrated template database is reused by later
     * runs; without one it is made anew by every JVM.
     *
     * @param upToVersion the newest version the template holds, or empty for all
     * @return the fingerprint, or empty
     */
    default Optional<String> schemaFingerprint(OptionalInt upToVersion) {
        return Optional.empty();
    }

    /**
     * The version of the newest migration, where the product can stop after a version.
     *
     * @return the newest version, or empty when {@link #migrate(ConfiguredDataSources, DatabaseConnectionConfig, int)} is not supported
     */
    default OptionalInt newestVersion() {
        return OptionalInt.empty();
    }

    /**
     * Applies the migrations up to and including {@code upToVersion}.
     *
     * @param dataSources used to connect to the database
     * @param config target database connection configuration
     * @param upToVersion the last version to apply
     * @throws SQLException if applying migrations fails
     */
    default void migrate(ConfiguredDataSources dataSources, DatabaseConnectionConfig config, int upToVersion) throws SQLException {
        throw new UnsupportedOperationException("the profile cannot migrate up to a version");
    }

    /**
     * Further properties of the JDBC driver for every connection of these databases: the pools of the leases and the connections that make, migrate and drop databases. A product
     * bounds one attempt to connect this way where its driver waits longer by default than a borrower of the pool does. The properties the library sets itself win over them.
     *
     * @return the driver's own names and values
     */
    default Map<String, String> driverProperties() {
        return Map.of();
    }

    /**
     * Statements that every connection of the pools of a lease runs when it is opened (a session setting).
     *
     * @return statements, in order
     */
    default List<String> sessionInitStatements() {
        return List.of();
    }

    /**
     * Whether a lease on MariaDB, MySQL or SQL Server is a new database made beside the configured one, so that leases run side by side. It is for a product whose statements
     * work in a database of any name: they name no database (MariaDB and MySQL, where a schema is a database) and rely on no default schema of the account (SQL Server).
     * Without it, or for an account that may not make databases, the configured database is leased to one test at a time. Oracle and Db2 make no database with a statement of
     * a session (<a href="https://docs.oracle.com/en/database/oracle/oracle-database/23/sqlrf/CREATE-PLUGGABLE-DATABASE.html">CREATE PLUGGABLE DATABASE</a> needs the
     * root container; Db2's <a href="https://www.ibm.com/docs/en/db2/11.5?topic=commands-create-database">CREATE DATABASE</a> is a command of the instance).
     *
     * @return {@code true} to lease new databases
     */
    default boolean leasesNewDatabases() {
        return false;
    }

    /**
     * The connections of {@link DatabaseLease#owner()}.
     *
     * @return pool size
     */
    default int poolSize() {
        return 4;
    }

    /**
     * The connections of {@link DatabaseLease#application()}.
     *
     * @return pool size
     */
    default int appPoolSize() {
        return 2;
    }
}
