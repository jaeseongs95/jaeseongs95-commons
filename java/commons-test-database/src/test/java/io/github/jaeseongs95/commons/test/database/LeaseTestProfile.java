// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import org.jspecify.annotations.NullMarked;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.DriverCopies;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/** The database of this module's own tests: two versions, each of one table, found through {@code META-INF/services}. */
@NullMarked
public final class LeaseTestProfile implements TestDatabaseProfile {
    static final String SCHEMA = "commons_test";
    static final String FIRST_TABLE = "lease_v1";
    static final String SECOND_TABLE = "lease_v2";
    private static final List<String> TABLES = List.of(FIRST_TABLE, SECOND_TABLE);
    private static final String COLUMNS = " (id INTEGER NOT NULL PRIMARY KEY, amount INTEGER NOT NULL)";

    private final Map<String, String> driverProperties;

    /** The profile that {@code META-INF/services} names. */
    public LeaseTestProfile() {
        this(Map.of());
    }

    LeaseTestProfile(Map<String, String> driverProperties) {
        this.driverProperties = driverProperties;
    }

    @Override
    public Map<String, String> driverProperties() {
        return driverProperties;
    }

    @Override
    public String propertyPrefix() {
        return "commons.test.database";
    }

    @Override
    public String environmentPrefix() {
        return "COMMONS_TEST_DB";
    }

    @Override
    public String schema() {
        return SCHEMA;
    }

    @Override
    public JdbcDrivers newDrivers() {
        return new JdbcDrivers("test-jdbc-driver", DriverCopies.temporaryFiles());
    }

    @Override
    public DataSourceFactory dataSources(Isolation isolation) {
        return new DataSourceFactory(isolation, new DataSourceFactory.PoolSettings("commons-test", Duration.ofSeconds(10), Duration.ofSeconds(30)));
    }

    @Override
    public Optional<String> schemaFingerprint(OptionalInt upToVersion) {
        return Optional.of(String.join(";", TABLES.subList(0, upToVersion.orElse(TABLES.size()))) + COLUMNS);
    }

    @Override
    public OptionalInt newestVersion() {
        return OptionalInt.of(TABLES.size());
    }

    @Override
    public void migrate(ConfiguredDataSources dataSources, DatabaseConnectionConfig config) throws SQLException {
        migrate(dataSources, config, TABLES.size());
    }

    @Override
    public void migrate(ConfiguredDataSources dataSources, DatabaseConnectionConfig config, int upToVersion) throws SQLException {
        try (Connection connection = dataSources.direct(config).getConnection(); Statement statement = connection.createStatement()) {
            DdlSyntax ddl = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).ddl();
            Optional<String> create = ddl.createSchema(SCHEMA);
            if (create.isPresent()) {
                boolean found;
                try (ResultSet rows = statement.executeQuery(ddl.schemaExistsQuery(SCHEMA))) {
                    found = rows.next();
                }
                if (!found) {
                    statement.execute(create.orElseThrow());
                }
            }
            for (String table : TABLES.subList(0, upToVersion)) {
                statement.execute("CREATE TABLE " + SCHEMA + "." + table + COLUMNS);
            }
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        }
    }
}
