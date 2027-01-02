// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

import org.jspecify.annotations.Nullable;

/**
 * Drivers that {@link JdbcDrivers} cannot use, which {@link PinnedJdbcDriverTest} packs into a jar. Like {@link FakeJdbcDriver} they name nothing but the JDK, because the class
 * loader of the jar sees nothing else.
 */
public abstract class BrokenDriver implements Driver {
    /** A driver without a public constructor without parameters. */
    public static final class NoConstructor extends BrokenDriver {
        private NoConstructor() {
        }
    }

    /** A driver whose constructor fails. */
    public static final class Failing extends BrokenDriver {
        public Failing() {
            throw new IllegalStateException("cannot start");
        }
    }

    /** A driver that cannot tell whether it takes a URL. */
    public static final class Unsure extends BrokenDriver {
        @Override
        public boolean acceptsURL(String url) throws SQLException {
            throw new SQLException("cannot tell");
        }
    }

    @Override
    public @Nullable Connection connect(String url, Properties info) {
        return null;
    }

    @Override
    public boolean acceptsURL(String url) throws SQLException {
        return false;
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
        throw new SQLFeatureNotSupportedException("The broken driver logs nothing.");
    }
}
