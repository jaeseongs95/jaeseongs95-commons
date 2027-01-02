// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.UUID;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;

/**
 * The leases of an H2 memory database: each is a database of its own inside this JVM, named after the one of the settings, so leases run side by side and no other JVM sees them.
 * It stays while no connection is open ({@code DB_CLOSE_DELAY=-1}) until the lease shuts it down
 * (<a href="https://h2database.com/html/features.html#in_memory_databases">In-Memory Databases</a>). A statement waits a minute for a lock unless the settings say how long:
 * H2's own two seconds are shorter than a test that holds one transaction open and watches another wait for it.
 */
final class MemoryDatabases {
    private static final String LOCK_TIMEOUT_MILLIS = "60000";

    private final TestDatabases databases;

    MemoryDatabases(TestDatabases databases) {
        this.databases = databases;
    }

    /** The URL of a database of its own: the name of {@code url} with a suffix, and the two settings a lease needs where the URL does not give them. */
    static String ownUrl(String url, String suffix) {
        int options = url.indexOf(';');
        StringBuilder own = new StringBuilder(options < 0 ? url : url.substring(0, options)).append('_').append(suffix);
        String given = options < 0 ? "" : url.substring(options);
        own.append(given);
        String folded = given.toUpperCase(Locale.ROOT);
        if (!folded.contains("DB_CLOSE_DELAY=")) {
            own.append(";DB_CLOSE_DELAY=-1");
        }
        if (!folded.contains("LOCK_TIMEOUT=")) {
            own.append(";LOCK_TIMEOUT=").append(LOCK_TIMEOUT_MILLIS);
        }
        return own.toString();
    }

    Lease lease(boolean empty, OptionalInt upTo) throws SQLException {
        String url = ownUrl(databases.settings().url(), UUID.randomUUID().toString().replace("-", ""));
        DatabaseConnectionConfig config = databases.config(url, databases.profile().poolSize());
        Lease lease = new Lease(databases, url, () -> shutDown(config));
        boolean made = false;
        try {
            try (Connection connection = databases.factory().direct(config).getConnection()) {
                SchemaTables.createSchemaIfMissing(connection, DatabaseProduct.H2, databases.schema());
            }
            if (!empty) {
                if (upTo.isPresent()) {
                    databases.profile().migrate(databases.factory(), config, upTo.getAsInt());
                } else {
                    databases.profile().migrate(databases.factory(), config);
                }
            }
            made = true;
            return lease;
        } finally {
            if (!made) {
                lease.close();
            }
        }
    }

    private void shutDown(DatabaseConnectionConfig config) throws SQLException {
        @Untainted String end = DatabaseProduct.H2.dialect().ddl().closeMemoryDatabase().orElseThrow(() -> new IllegalStateException("H2 states no way to end a memory database"));
        try (Connection connection = databases.factory().direct(config).getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(end);
        }
    }
}
