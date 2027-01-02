// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

/** What a test does to a pool it made. */
public final class Pools {
    /** How long a borrow after an eviction waits for the pool to open a connection again. */
    private static final long FIRST_CONNECTION_MILLIS = 10_000;

    private Pools() {
    }

    /**
     * Replaces the connections of {@code pool} with new ones, and returns only when the pool holds them again: for a test that changed the schema under a pool. The eviction closes
     * every idle connection at once and the pool opens the new ones in the background, one after the other; a borrower waits only connectionTimeout (the product's), which is meant
     * for a connection another call gives back and never for one to be opened. A test right after the eviction that borrowed before the openings were done failed with no connection.
     * So every vacant place is borrowed here, each with the time of an opening, holding them all so that each borrow is a new connection, and given back: the pool is full again before
     * the next borrower comes. A connection in use elsewhere is replaced when it is given back.
     *
     * @param pool HikariCP data source whose connections are evicted and reopened
     * @throws SQLException if borrowing or closing replacement connections fails
     */
    public static void renewConnections(HikariDataSource pool) throws SQLException {
        HikariPoolMXBean connections = pool.getHikariPoolMXBean();
        connections.softEvictConnections();
        int vacant = pool.getMaximumPoolSize() - connections.getActiveConnections();
        List<Connection> opened = new ArrayList<>();
        Throwable primary = null;
        SQLException closeFailure = null;
        try {
            for (int index = 0; index < vacant; index++) {
                opened.add(borrowNew(pool));
            }
        } catch (Throwable notOpened) {
            primary = notOpened;
            throw notOpened;
        } finally {
            for (Connection connection : opened) {
                try {
                    connection.close();
                } catch (SQLException notReturned) {
                    if (primary != null) {
                        primary.addSuppressed(notReturned);
                    } else if (closeFailure == null) {
                        closeFailure = notReturned;
                    } else {
                        closeFailure.addSuppressed(notReturned);
                    }
                }
            }
        }
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    /** A connection of the pool, asked for again after each of the pool's own short waits until the time of an opening is over. */
    private static Connection borrowNew(HikariDataSource pool) throws SQLException {
        long start = System.nanoTime();
        while (true) {
            try {
                return pool.getConnection();
            } catch (SQLTransientConnectionException notYetOpen) {
                if (System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(FIRST_CONNECTION_MILLIS)) {
                    throw notYetOpen;
                }
            }
        }
    }
}
