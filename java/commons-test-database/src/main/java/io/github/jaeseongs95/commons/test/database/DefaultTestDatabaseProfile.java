// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.DriverCopies;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * The profile of tests that have no migration of their own and make the tables they need: the schema is made where the product makes one by a statement, and nothing else.
 * The library does not register it. A build that wants it names this class, or a subclass that changes the pools, in {@code META-INF/services}.
 */
public class DefaultTestDatabaseProfile implements TestDatabaseProfile {
    private final String propertyPrefix;
    private final String environmentPrefix;
    private final @Untainted String schema;

    /** The settings {@code commons.test.database.*}, else {@code COMMONS_TEST_DB_*}, and the schema {@code commons_test}. */
    public DefaultTestDatabaseProfile() {
        this("commons.test.database", "COMMONS_TEST_DB", "commons_test");
    }

    /**
     * A profile with names of its own.
     *
     * @param propertyPrefix the start of the system properties of the settings
     * @param environmentPrefix the start of the environment variables of the settings
     * @param schema the schema of the tests, lower-case letters, digits and underscores
     */
    public DefaultTestDatabaseProfile(String propertyPrefix, String environmentPrefix, @Untainted String schema) {
        this.propertyPrefix = Objects.requireNonNull(propertyPrefix, "propertyPrefix");
        this.environmentPrefix = Objects.requireNonNull(environmentPrefix, "environmentPrefix");
        this.schema = Objects.requireNonNull(schema, "schema");
    }

    @Override
    public String propertyPrefix() {
        return propertyPrefix;
    }

    @Override
    public String environmentPrefix() {
        return environmentPrefix;
    }

    @Override
    public @Untainted String schema() {
        return schema;
    }

    @Override
    public JdbcDrivers newDrivers() {
        return new JdbcDrivers("test-jdbc-driver", DriverCopies.temporaryFiles());
    }

    @Override
    public DataSourceFactory dataSources(Isolation isolation) {
        // A borrower waits this long for a connection to come back; a test server that has only just started answers its first login slowly.
        return new DataSourceFactory(isolation, new DataSourceFactory.PoolSettings("commons-test", Duration.ofSeconds(10), Duration.ofSeconds(30)));
    }

    @Override
    public void migrate(ConfiguredDataSources dataSources, DatabaseConnectionConfig config) throws SQLException {
        // A new database has no schema of this name, and a test may make a table in it before any migrator runs.
        try (Connection connection = dataSources.direct(config).getConnection(); Statement statement = connection.createStatement()) {
            DdlSyntax ddl = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).ddl();
            Optional<@Untainted String> create = ddl.createSchema(schema);
            if (create.isEmpty()) {
                return;
            }
            boolean found;
            try (ResultSet rows = statement.executeQuery(ddl.schemaExistsQuery(schema))) {
                found = rows.next();
            }
            if (!found) {
                statement.execute(create.orElseThrow());
                if (!connection.getAutoCommit()) {
                    connection.commit();
                }
            }
        }
    }
}
