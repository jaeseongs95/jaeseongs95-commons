// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

import org.jspecify.annotations.Nullable;

/**
 * A JDBC driver of no database, which {@link JdbcDriversTest} packs into a jar of its own to show how the product finds the user's driver: it is a {@link Driver} for the URL form
 * {@code jdbc:fake:}, and it takes no connection (it is never asked for one). It names nothing but the JDK, because the jar it is packed in is read by a class loader whose parent
 * is the platform class loader: the test classes are not visible there, as no class of the application is visible to a user's driver.
 *
 * <p>Like every JDBC 4 driver (pgjdbc's {@code org.postgresql.Driver} among them), it registers an instance of its own with {@link DriverManager} when its class is loaded. That
 * registration holds the class, and so the class loader that read the jar, for as long as it stays: {@link #registeredHere()} tells whether it is still there.
 */
public final class FakeJdbcDriver implements Driver {
    /** The form of URL this driver takes. */
    public static final String URL_PREFIX = "jdbc:fake:";

    static {
        try {
            DriverManager.registerDriver(new FakeJdbcDriver());
        } catch (SQLException refused) {
            throw new ExceptionInInitializerError(refused);
        }
    }

    /**
     * Whether an instance of this very class (of the class loader that loaded it) is registered with {@link DriverManager}. It is asked from inside that class loader: the list
     * {@link DriverManager#drivers()} gives a caller holds only the drivers its own class loader sees as the same class, so a test class of the application could not see it.
     */
    public static boolean registeredHere() {
        return DriverManager.drivers().anyMatch(driver -> driver.getClass() == FakeJdbcDriver.class);
    }

    @Override
    public @Nullable Connection connect(String url, Properties info) {
        return null; // the JDBC contract for a URL the driver does not take; this driver takes no connection at all
    }

    @Override
    public boolean acceptsURL(String url) {
        return url.startsWith(URL_PREFIX);
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
        return new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
        return 1;
    }

    @Override
    public int getMinorVersion() {
        return 0;
    }

    @Override
    public boolean jdbcCompliant() {
        return false;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException("The fake driver logs nothing.");
    }
}
