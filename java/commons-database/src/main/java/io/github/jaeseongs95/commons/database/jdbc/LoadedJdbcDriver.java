// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Driver;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A driver loaded by {@link JdbcDrivers}, and the hold on its class loader and jar copies. Those who ask for the same jars and class share one, which ends when the last
 * of them closes; closing the {@link JdbcDrivers} closes every one.
 */
public final class LoadedJdbcDriver implements AutoCloseable {
    private final Driver driver;
    private final Runnable release;
    private final AtomicBoolean closed = new AtomicBoolean();

    LoadedJdbcDriver(Driver driver, Runnable release) {
        this.driver = driver;
        this.release = release;
    }

    /**
     * The driver. It is not on {@link java.sql.DriverManager} by an act of this library.
     *
     * @return the driver
     */
    public Driver driver() {
        return driver;
    }

    /**
     * Gives this hold up. The last one takes the driver's registrations off {@link java.sql.DriverManager}, closes the class loader and removes the jar copies. A second call does
     * nothing.
     *
     * @throws io.github.jaeseongs95.commons.database.DatabaseException when one of these fails
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            release.run();
        }
    }
}
