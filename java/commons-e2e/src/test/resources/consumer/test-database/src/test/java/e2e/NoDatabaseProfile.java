// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package e2e;

import org.springframework.transaction.annotation.Isolation;

import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.JdbcDrivers;
import io.github.jaeseongs95.commons.test.database.TestDatabaseProfile;

/** The profile of a build that names no database: nothing is ever connected, so the drivers and the migrations are never asked for. */
public final class NoDatabaseProfile implements TestDatabaseProfile {
    @Override
    public String propertyPrefix() {
        return "e2e.nodatabase";
    }

    @Override
    public String environmentPrefix() {
        return "E2E_NODATABASE";
    }

    @Override
    public String schema() {
        return "e2e";
    }

    @Override
    public JdbcDrivers newDrivers() {
        throw new UnsupportedOperationException("no database is named");
    }

    @Override
    public DataSourceFactory dataSources(JdbcDrivers drivers, Isolation isolation, PrivateStorage storage) {
        throw new UnsupportedOperationException("no database is named");
    }

    @Override
    public void migrate(DataSourceFactory dataSources, DatabaseConnectionConfig config) {
        throw new UnsupportedOperationException("no database is named");
    }
}
