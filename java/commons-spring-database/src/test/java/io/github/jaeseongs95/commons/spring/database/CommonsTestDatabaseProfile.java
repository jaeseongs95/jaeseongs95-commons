// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.time.Duration;
import java.util.Set;

import org.jspecify.annotations.NullMarked;
import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JarCopier;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.test.database.TestDatabaseProfile;

/**
 * The database of this module's database tests, found through {@code META-INF/services}. There is nothing to migrate and no row to keep: every test makes its own tables and drops them.
 */
@NullMarked
public final class CommonsTestDatabaseProfile implements TestDatabaseProfile {
    /** A borrower of the shared pool waits for a connection another test gives back. */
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
    public String schema() {
        return "commons_test";
    }

    @Override
    public Set<String> keptTables() {
        return Set.of();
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
    public void migrate(DataSourceFactory dataSources, DatabaseConnectionConfig config) {
        // The schema has no migration.
    }
}
