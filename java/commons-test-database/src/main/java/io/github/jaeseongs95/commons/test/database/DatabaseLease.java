// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.transaction.annotation.Isolation;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;

/**
 * A database that one test owns until it closes the lease ({@link TestDatabases}). Nothing another test or another JVM writes is in it. Pools and connections open when they are first
 * asked for, and {@link #close()} closes them all; a method called afterwards fails.
 */
public interface DatabaseLease extends AutoCloseable {
    /**
     * The settings a product under test connects with: the account that owns the schema and a pool of {@link TestDatabaseProfile#poolSize()}.
     *
     * @return connection configuration
     */
    DatabaseConnectionConfig config();

    /**
     * The same with another pool size.
     *
     * @param poolSize maximum connection pool size
     * @return connection configuration
     */
    DatabaseConnectionConfig config(int poolSize);

    /**
     * The product of the database.
     *
     * @return the product
     */
    DatabaseProduct product();

    /**
     * The data sources of the configured accounts, over which the pools of this lease are made.
     *
     * @return the data sources
     */
    ConfiguredDataSources dataSources();

    /**
     * As {@link #dataSources()}, with the transactions of the pools at {@code isolation}.
     *
     * @param isolation the isolation of the transactions
     * @return the data sources
     */
    ConfiguredDataSources dataSources(Isolation isolation);

    /**
     * The pool of the account that owns the schema, with the options of {@link TestDatabaseProfile#poolOptions()}. The lease closes it.
     *
     * @return the pool, to borrow from
     */
    DataSource owner();

    /**
     * The pool of the less privileged account. The lease closes it.
     *
     * @return the pool, to borrow from
     * @throws IllegalStateException if the settings name no application account; the owner is never used instead
     */
    DataSource application();

    /**
     * A pool of the owner account of its own. The caller may close it, which gives its connections back to the count of {@link TestDatabases} at once; the lease closes it at
     * the latest.
     *
     * @param size maximum number of connections
     * @param initSql statements each connection runs when it is opened, after {@link TestDatabaseProfile#sessionInitStatements()}
     * @return the pool
     */
    HikariDataSource newPool(int size, List<String> initSql);

    /**
     * Who waits for whom in this database, asked on a connection of its own, outside every pool.
     *
     * @return the observer
     */
    LockWaits lockWaits();

    /**
     * The {@link #owner()} pool with {@code free} connections left to borrow.
     *
     * @param free number of connections to leave available; must not be negative
     * @return a handle holding the other connections until closed
     * @throws SQLException if borrowing connections fails
     */
    ScarcePool leaving(int free) throws SQLException;

    /**
     * Closes every pool of this lease, those of {@link #newPool} included, and the observing connection of {@link #lockWaits()}, and keeps the database: nothing of this lease
     * is connected to it afterwards, which a database that is copied needs ({@link TestDatabases#copyOf}). A later {@link #owner()}, {@link #application()} or
     * {@link #lockWaits()} opens anew.
     *
     * @throws IllegalStateException if the lease is closed
     */
    void closePools();

    /** Closes the pools and gives the database back (a copy is dropped). Closing twice does nothing. */
    @Override
    void close();
}
