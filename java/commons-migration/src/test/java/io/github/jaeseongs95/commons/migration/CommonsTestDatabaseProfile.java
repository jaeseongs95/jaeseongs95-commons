// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.NullMarked;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JarCopier;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.test.database.TestDatabaseProfile;

/**
 * The database of this module's database tests, found through {@code META-INF/services}. There is nothing to migrate but the schema itself: a test makes its own tables in a database that only it uses.
 */
@NullMarked
public final class CommonsTestDatabaseProfile implements TestDatabaseProfile {
    /** A borrower of a pool waits this long for a connection to come back. */
    private static final Duration BORROW_WAIT = Duration.ofSeconds(10);
    /** A test server that has only just started answers its first login slowly. */
    private static final Duration FIRST_CONNECTION_WAIT = Duration.ofSeconds(30);

    @Override
    public String propertyPrefix() {
        return "commons.test.database";
    }

    @Override
    public String environmentPrefix() {
        return "COMMONS_TEST_DB";
    }

    @Override
    public @Untainted String schema() {
        return "commons_test";
    }

    @Override
    public JdbcDrivers newDrivers() {
        return new JdbcDrivers("test-jdbc-driver", JarCopier.temporaryFiles());
    }

    @Override
    public DataSourceFactory dataSources(JdbcDrivers drivers, Isolation isolation, PrivateStorage storage) {
        return new DataSourceFactory(drivers, isolation, storage, new DataSourceFactory.PoolSettings("commons-test", BORROW_WAIT, FIRST_CONNECTION_WAIT));
    }

    @Override
    public void migrate(DataSourceFactory dataSources, DatabaseConnectionConfig config) throws SQLException {
        // A new database has no schema of this name, and a test may make a table in it before any migrator runs.
        try (Connection connection = dataSources.direct(config).getConnection(); Statement statement = connection.createStatement()) {
            DdlSyntax ddl = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName()).ddl();
            Optional<@Untainted String> create = ddl.createSchema(schema());
            if (create.isEmpty()) {
                return;
            }
            boolean found;
            try (ResultSet rows = statement.executeQuery(ddl.schemaExistsQuery(schema()))) {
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
