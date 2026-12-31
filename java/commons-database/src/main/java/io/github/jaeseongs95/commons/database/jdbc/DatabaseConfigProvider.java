// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

/**
 * Where the connection settings of a database come from. The database is a service the user runs, so a provider only says how to reach it; the preparation
 * (migrations, the pool) is the caller's and is the same for every provider. {@link RemoteConfigProvider} takes the settings the user gives.
 */
public interface DatabaseConfigProvider {
    /**
     * Returns how to reach the database. Failures are {@link io.github.jaeseongs95.commons.database.DatabaseException} with a fixed code.
     *
     * @return the verified database connection configuration
     */
    DatabaseConnectionConfig provide();

    /** Ends what {@link #provide()} started, if this provider started anything. */
    default void stop() {
    }
}
