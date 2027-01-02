// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

/**
 * The most connections the leases of one JVM hold together; {@link Integer#MAX_VALUE} where there is no limit.
 *
 * @param owner of the account that owns the schema
 * @param application of the less privileged account
 * @param database of both accounts on the configured database; only leases that are on that database count against it
 */
record ConnectionLimits(int owner, int application, int database) {
    /** Connections of an account or a database kept free of leases, for the sweep and the check of the account. */
    private static final int KEPT_FREE = 2;

    static ConnectionLimits none() {
        return new ConnectionLimits(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    /**
     * The limits of what PostgreSQL states, {@code -1} for no limit. A database's limit counts the connections to that database alone, so it says nothing about a lease on a copy.
     */
    static ConnectionLimits of(int ownerRole, int applicationRole, int database, boolean onTheConfiguredDatabase) {
        return new ConnectionLimits(free(ownerRole), free(applicationRole), onTheConfiguredDatabase ? free(database) : Integer.MAX_VALUE);
    }

    private static int free(int stated) {
        return stated < 0 ? Integer.MAX_VALUE : Math.max(0, stated - KEPT_FREE);
    }

    ConnectionLimits withOwner(int limit) {
        return new ConnectionLimits(limit, application, database);
    }
}
