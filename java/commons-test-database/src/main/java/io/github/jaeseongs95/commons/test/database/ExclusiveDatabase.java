// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.Semaphore;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;

/**
 * The lease where the configured database cannot be copied (every product but PostgreSQL, and a PostgreSQL account that may not make databases): one lease at a time on that
 * database, across JVMs by a lock of the database that ends with the session holding it. The lease starts with the schema emptied and migrated anew, so it reads nothing an earlier
 * one wrote.
 *
 * <p>The lock is the product's lock of a name where its dialect has one ({@code SqlDialect#sessionLockQuery}), which ends with the session that holds it
 * (<a href="https://www.postgresql.org/docs/current/explicit-locking.html#ADVISORY-LOCKS">PostgreSQL</a>,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/locking-functions.html">MySQL</a>, <a href="https://mariadb.com/kb/en/get_lock/">MariaDB</a>,
 * <a href="https://learn.microsoft.com/en-us/sql/relational-databases/system-stored-procedures/sp-getapplock-transact-sql">SQL Server</a>,
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/arpls/DBMS_LOCK.html">Oracle</a>). Db2 has no such lock: an exclusive lock on a table made for it,
 * held by an open transaction until it commits or rolls back (<a href="https://www.ibm.com/docs/en/db2/11.5?topic=statements-lock-table">LOCK TABLE</a>).
 */
final class ExclusiveDatabase {
    private static final Logger LOG = LoggerFactory.getLogger(ExclusiveDatabase.class);
    /** A waiter for a dropped table comes again; only a lock that cannot be taken at all reaches this. */
    private static final int LOCK_ATTEMPTS = 100;

    private final TestDatabases databases;
    private final Semaphore inThisJvm = new Semaphore(1, true);
    private volatile @Nullable Thread holder;
    private volatile long session;

    ExclusiveDatabase(TestDatabases databases) {
        this.databases = databases;
    }

    /** The tests that wait for the database in this JVM. */
    int waiting() {
        return inThisJvm.getQueueLength();
    }

    long session() {
        return session;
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
            session = LockWaits.sessionOf(held, product);
            lock(held, product);
            permits = databases.reserveForLease();
            emptyAndMigrate(product, empty, upTo);
            Connection locked = held;
            Lease lease = new Lease(databases, databases.settings().url(), () -> release(locked, product));
            lease.returnsAtTheEnd(permits);
            leased = true;
            return lease;
        } finally {
            if (!leased) {
                Connection locked = held;
                List<AutoCloseable> steps = new ArrayList<>();
                steps.add(() -> release(locked, DatabaseProduct.ofJdbcUrl(databases.settings().url())));
                if (permits != null) {
                    steps.add(permits);
                }
                Closing.runAll(steps);
            }
        }
    }

    private void lock(Connection connection, DatabaseProduct product) throws SQLException {
        @Untainted String schema = databases.schema();
        var named = product.dialect().sessionLockQuery(SessionLock.keyOf("exclusive:" + schema));
        if (named.isPresent()) {
            try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(named.orElseThrow())) {
                SessionLock.requireRow(row);
                if (row.getInt(1) != 1) {
                    throw new SQLException("the lock of the test database was not obtained");
                }
                return;
            } catch (SQLException failure) {
                if (!mayNotUseTheLock(failure)) {
                    throw failure;
                }
                LOG.warn("The account may not use the named lock of {}; the lease locks a table of the schema instead, which stays there. {}", product, failure.getMessage());
            }
        }
        lockTable(connection, product, schema);
    }

    /** Oracle without EXECUTE on DBMS_LOCK: the function does not compile (ORA-06550, ORA-06553, ORA-00904). */
    private static boolean mayNotUseTheLock(SQLException failure) {
        int code = failure.getErrorCode();
        return code == 6550 || code == 6553 || code == 904;
    }

    /**
     * The lock of a table. Where DDL is part of the transaction (Db2) the table is dropped before the lock ends, so a waiter's statement fails on a table that is gone: it makes
     * the table again and locks that one.
     */
    private static void lockTable(Connection connection, DatabaseProduct product, @Untainted String schema) throws SQLException {
        @Untainted String table = schema + "." + SchemaTables.LEASE_TABLE;
        String lock = product.dialect().lockTableExclusive(table)
                .orElseThrow(() -> new IllegalStateException("no lock for an exclusive lease on " + product));
        SchemaTables.createSchemaIfMissing(connection, product, schema);
        for (int attempt = 1; ; attempt++) {
            try {
                makeLeaseTable(connection, schema, table);
                connection.setAutoCommit(false);
                try (Statement statement = connection.createStatement()) {
                    statement.execute(lock);
                }
                return;
            } catch (SQLException failure) {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                    connection.setAutoCommit(true);
                }
                if (product.ddl().ddlCommitsImmediately() || attempt == LOCK_ATTEMPTS) {
                    throw failure;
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
            // A product that drops a schema with its contents drops the managed schemas; the others empty the one schema of the profile.
            if (product.ddl().dropSchemaWithContents(databases.schema()).isPresent()) {
                SchemaTables.dropManagedSchemas(connection, product, databases.schema());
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

    /** Closing the connection ends its transaction and its session, and with them the lock. A locked table whose DDL is transactional is dropped first. */
    private void release(@Nullable Connection held, DatabaseProduct product) throws SQLException {
        try (held) {
            if (held != null && !held.getAutoCommit()) {
                if (product.ddl().ddlCommitsImmediately()) {
                    held.rollback();
                } else {
                    try (Statement statement = held.createStatement()) {
                        statement.execute(product.ddl().dropTableForGood(databases.schema() + "." + SchemaTables.LEASE_TABLE));
                    }
                    held.commit();
                }
            }
        } finally {
            session = 0;
            holder = null;
            inThisJvm.release();
        }
    }
}
