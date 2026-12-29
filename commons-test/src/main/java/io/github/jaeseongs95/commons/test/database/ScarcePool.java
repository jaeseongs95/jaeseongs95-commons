// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/**
 * A case that is about a pool with few connections (a pool of one that is exhausted, a pool of one that reuses its connection) runs on the one shared pool
 * ({@link TestDatabaseExtension#pool()}) made scarce: the connections above the {@code free} it leaves are borrowed and kept, so the caller sees a pool of
 * {@code free} connections, with the wait for a connection that the product's factory gives its pools (the shared pool is that factory's, and so is its wait). Closing it
 * gives the connections back. No pool of its own is made, so the account's connection limit is not touched.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class ScarcePool implements AutoCloseable {
    private final DataSource pool;
    private final List<Connection> held = new ArrayList<>();

    /** The shared pool with {@code free} connections left to borrow. */
    public static ScarcePool leaving(int free) throws SQLException {
        DataSource shared = TestDatabaseExtension.pool();
        ScarcePool scarce = new ScarcePool(shared);
        try {
            for (int taken = TestDatabaseExtension.poolSize() - free; taken > 0; taken--) {
                scarce.held.add(shared.getConnection());
            }
        } catch (SQLException | RuntimeException failure) {
            scarce.close();
            throw failure;
        }
        return scarce;
    }

    /** The scarce pool, which is the shared one: borrow from it as from any pool. */
    public DataSource dataSource() {
        return pool;
    }

    @Override
    public void close() throws SQLException {
        SQLException failed = null;
        for (Connection connection : held) {
            try {
                connection.close();
            } catch (SQLException failure) {
                if (failed == null) {
                    failed = failure;
                } else {
                    failed.addSuppressed(failure);
                }
            }
        }
        held.clear();
        if (failed != null) {
            throw failed;
        }
    }
}
