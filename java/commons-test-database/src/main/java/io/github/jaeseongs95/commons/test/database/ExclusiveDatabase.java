// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.Semaphore;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;

/**
 * The lease where the configured database cannot be copied (every product but PostgreSQL, and a PostgreSQL account that may not make databases): one lease at a time on that
 * database, across JVMs by a lock of the database that ends with the session holding it. The lease starts with the schema emptied and migrated anew, so it reads nothing an earlier
 * one wrote.
 *
 * <p>The lock is an advisory lock on PostgreSQL, {@code GET_LOCK} on MySQL and MariaDB (<a href="https://dev.mysql.com/doc/refman/8.4/en/locking-functions.html">Locking
 * Functions</a>) and elsewhere an exclusive lock on a table made for it, held by an open transaction
 * (<a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/LOCK-TABLE.html">LOCK TABLE</a>).
 */
final class ExclusiveDatabase {
    /** MariaDB refuses a negative timeout of GET_LOCK, so the wait without an end is a year. */
    private static final int LOCK_SECONDS = 31_536_000;

    private final TestDatabases databases;
    private final Semaphore inThisJvm = new Semaphore(1, true);
    private volatile @Nullable Thread holder;

    ExclusiveDatabase(TestDatabases databases) {
        this.databases = databases;
    }

    /** The tests that wait for the database in this JVM. */
    int waiting() {
        return inThisJvm.getQueueLength();
    }

    /** The database first, in this JVM and then across JVMs, and the connections after it: a test that waits holds none. */
    Lease lease(boolean empty, OptionalInt upTo) throws SQLException {
        if (holder == Thread.currentThread()) {
            throw new IllegalStateException("this database cannot be copied, so a test holds one lease of it at a time");
        }
        try {
            inThisJvm.acquire();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the test database", interrupted);
        }
        holder = Thread.currentThread();
        Connection held = null;
        AutoCloseable permits = null;
        boolean leased = false;
        try {
            DatabaseConnectionConfig config = databases.config(databases.settings().url(), 1);
            SchemaTables.createNamedDatabase(databases.factory(), config, databases.schema());
            held = databases.factory().direct(config).getConnection();
            DatabaseProduct product = DatabaseProduct.ofJdbcUrl(config.jdbcUrl());
            lock(held, product);
            permits = databases.reserveForLease();
            emptyAndMigrate(product, empty, upTo);
            Connection locked = held;
            Lease lease = new Lease(databases, databases.settings().url(), () -> release(locked));
            lease.returnsAtTheEnd(permits);
            leased = true;
            return lease;
        } finally {
            if (!leased) {
                Connection locked = held;
                List<AutoCloseable> steps = new ArrayList<>();
                steps.add(() -> release(locked));
                if (permits != null) {
                    steps.add(permits);
                }
                Closing.runAll(steps);
            }
        }
    }

    private void lock(Connection connection, DatabaseProduct product) throws SQLException {
        @Untainted String schema = databases.schema();
        switch (product) {
            case POSTGRESQL -> SessionLock.acquire(connection, SessionLock.keyOf("exclusive:" + schema), false);
            case MYSQL, MARIADB -> {
                // A lock name is server-wide and at most 64 characters.
                String name = "test-lease:" + HexFormat.of().formatHex(SessionLock.sha256(schema), 0, 16);
                try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
                    statement.setString(1, name);
                    statement.setInt(2, LOCK_SECONDS);
                    try (ResultSet row = statement.executeQuery()) {
                        SessionLock.requireRow(row);
                        if (row.getInt(1) != 1) {
                            throw new SQLException("the lock of the test database was not obtained");
                        }
                    }
                }
            }
            default -> {
                @Untainted String table = schema + "." + SchemaTables.LEASE_TABLE;
                SchemaTables.createSchemaIfMissing(connection, product, schema);
                makeLeaseTable(connection, schema, table);
                String lock = product.dialect().lockTableExclusive(table)
                        .orElseThrow(() -> new IllegalStateException("no lock for an exclusive lease on " + product));
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    statement.execute(lock);
                }
            }
        }
    }

    private static void makeLeaseTable(Connection connection, String schema, @Untainted String table) throws SQLException {
        SchemaMetadata metadata = new SchemaMetadata(connection, schema);
        if (metadata.hasTable(SchemaTables.LEASE_TABLE)) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE " + table + " (id INTEGER NOT NULL)");
        } catch (SQLException failure) {
            // Another JVM may have made it in between.
            if (!metadata.hasTable(SchemaTables.LEASE_TABLE)) {
                throw failure;
            }
        }
    }

    private void emptyAndMigrate(DatabaseProduct product, boolean empty, OptionalInt upTo) throws SQLException {
        DatabaseConnectionConfig config = databases.config(databases.settings().url(), databases.profile().poolSize());
        try (Connection connection = databases.factory().direct(config).getConnection()) {
            if (product == DatabaseProduct.POSTGRESQL) {
                SchemaTables.dropManagedSchemas(connection, databases.schema());
            } else {
                SchemaTables.createSchemaIfMissing(connection, product, databases.schema());
                SchemaTables.dropTables(connection, product, databases.schema());
            }
        }
        if (empty) {
            return;
        }
        if (upTo.isPresent()) {
            databases.profile().migrate(databases.factory(), config, upTo.getAsInt());
        } else {
            databases.profile().migrate(databases.factory(), config);
        }
    }

    /** Closing the connection ends its transaction and its session, and with them the lock. */
    private void release(@Nullable Connection held) throws SQLException {
        try (held) {
            if (held != null && !held.getAutoCommit()) {
                held.rollback();
            }
        } finally {
            holder = null;
            inThisJvm.release();
        }
    }
}
