// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Connections that run statements when they are opened ({@link DataSourceFactory.PoolOptions#connectionInitSql()}). A connection whose statement fails is closed and the failure is
 * the caller's.
 */
final class InitializedDataSource extends DelegatingDataSource {
    private final List<@Untainted String> statements;

    InitializedDataSource(DataSource source, List<@Untainted String> statements) {
        super(source);
        this.statements = List.copyOf(statements);
    }

    /** Runs the statements and keeps what they set: committed where the connection does not commit by itself. */
    static void run(Connection connection, List<@Untainted String> statements) throws SQLException {
        if (statements.isEmpty()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            for (@Untainted String sql : statements) {
                statement.execute(sql);
            }
        }
        if (!connection.getAutoCommit()) {
            connection.commit();
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        Connection connection = super.getConnection();
        try {
            run(connection, statements);
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.close();
            } catch (SQLException notClosed) {
                failure.addSuppressed(notClosed);
            }
            throw failure;
        }
        return connection;
    }
}
