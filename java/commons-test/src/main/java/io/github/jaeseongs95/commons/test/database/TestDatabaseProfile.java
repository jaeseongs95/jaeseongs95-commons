// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;

/**
 * What a product says about its own database to {@link TestDatabase}. A product implements it once, in its test sources or test fixtures, and names the class in
 * {@code META-INF/services/io.github.jaeseongs95.commons.test.database.TestDatabaseProfile}; it is found by {@link java.util.ServiceLoader}, so the class is public with a public
 * constructor without arguments, and a class path has exactly one. A JVM that a test starts finds it the same way.
 */
public interface TestDatabaseProfile {
    /**
     * The start of the system properties of the connection, without the last dot: {@code <prefix>.url}, {@code .user}, {@code .passwordFile}, {@code .driverPath}.
     *
     * @return system property prefix without a trailing dot
     */
    String propertyPrefix();

    /**
     * The start of the environment variables of the connection, without the last underscore: {@code <prefix>_URL}, {@code _USER}, {@code _PASSWORD_FILE}, {@code _DRIVER_PATH}.
     *
     * @return environment variable prefix without a trailing underscore
     */
    String environmentPrefix();

    /**
     * The schema of the product's tables, in lower case (letters, digits, underscores). A test may make more schemas named by this, {@code _} and a name.
     *
     * @return lower-case business schema name
     */
    String schema();

    /**
     * The tables of the schema, in lower case, whose rows {@link TestDatabase#clearData()} keeps: the migration histories and the rows the migrations load.
     *
     * @return set of lower-case table names preserved across test data clears
     */
    Set<String> keptTables();

    /**
     * A new set of the JDBC drivers the user gives, which lives as long as the test JVM and is closed with it.
     *
     * @return newly created {@link JdbcDrivers} instance
     */
    JdbcDrivers newDrivers();

    /**
     * The product's way to a connection over {@code drivers}, with the isolation of its transactions and the storage its password file is read through.
     *
     * @param drivers shared JDBC driver loader
     * @param isolation transaction isolation level for created pools
     * @param storage private storage used to read password files
     * @return configured {@link DataSourceFactory}
     */
    DataSourceFactory dataSources(JdbcDrivers drivers, Isolation isolation, PrivateStorage storage);

    /**
     * Applies the product's pending migrations to the database of {@code config}.
     *
     * @param dataSources factory used to connect to the database
     * @param config target database connection configuration
     * @throws SQLException if applying migrations fails
     */
    void migrate(DataSourceFactory dataSources, DatabaseConnectionConfig config) throws SQLException;

    /**
     * Puts back the rows the schema cannot be without (rows a migration made that {@link TestDatabase#clearData()} removed). Called after the tables were emptied, when there
     * was a table to empty.
     *
     * @param connection a connection of the test pool with auto-commit on
     * @param emptied the tables that were emptied, as {@code <schema>.<name>}
     * @throws SQLException if restoring required rows fails
     */
    default void afterClear(Connection connection, List<String> emptied) throws SQLException {
    }
}
