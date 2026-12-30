// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 * Takes off {@link DriverManager} the drivers that the class loader of this class registered. {@link JdbcDrivers} does not run this class as the application loaded it: it defines
 * a copy of it in the class loader of a driver location and runs that copy, because {@link DriverManager} shows a caller, and lets a caller take off, only the drivers its own
 * class loader sees as the same class. A JDBC 4 driver registers an instance of its own when its class is loaded (that instance is not the one {@link java.util.ServiceLoader}
 * gives), so only a class of that loader finds it.
 *
 * <p>It names nothing but the JDK: the parent of a driver location's class loader is the platform class loader, where no class of the application is seen. It is public, with
 * a public constructor, because the copy is in another runtime package than {@link JdbcDrivers}.
 */
public final class DriverDeregistration implements Runnable {
    /** Creates a driver deregistration task for invocation inside a driver class loader. */
    public DriverDeregistration() {
    }

    /** Takes off every registered driver whose class this class's own class loader defined. */
    @Override
    public void run() {
        ClassLoader own = DriverDeregistration.class.getClassLoader();
        List<Driver> registered = new ArrayList<>();
        for (Enumeration<Driver> drivers = DriverManager.getDrivers(); drivers.hasMoreElements();) {
            Driver driver = drivers.nextElement();
            if (driver.getClass().getClassLoader() == own) {
                registered.add(driver);
            }
        }
        for (Driver driver : registered) {
            try {
                DriverManager.deregisterDriver(driver);
            } catch (SQLException refused) {
                throw new IllegalStateException("The JDBC driver " + driver.getClass().getName() + " could not be taken off the DriverManager.", refused);
            }
        }
    }
}
