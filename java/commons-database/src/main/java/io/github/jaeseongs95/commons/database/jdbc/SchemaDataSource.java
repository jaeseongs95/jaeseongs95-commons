// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DelegatingDataSource;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * Sets the schema on every connection as it is opened, while it is in auto-commit: the setting is then committed, and no later rollback of the pool's takes it back (a schema
 * set by the pool on a connection without auto-commit is lost with the first rollback). The schema need not exist yet.
 */
final class SchemaDataSource extends DelegatingDataSource {
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final String schema;

    SchemaDataSource(DataSource target, String schema) {
        super(target);
        if (!NAME.matcher(schema).matches()) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "Not a schema name: " + schema);
        }
        this.schema = schema;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return inSchema(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return inSchema(super.getConnection(username, password));
    }

    private Connection inSchema(Connection connection) throws SQLException {
        try {
            // The database folds an unquoted name; setSchema takes the name as it is stored.
            var metadata = connection.getMetaData();
            String stored = metadata.storesUpperCaseIdentifiers() ? schema.toUpperCase(Locale.ROOT)
                    : metadata.storesLowerCaseIdentifiers() ? schema.toLowerCase(Locale.ROOT) : schema;
            connection.setSchema(stored);
            return connection;
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.close();
            } catch (SQLException alsoFailed) {
                failure.addSuppressed(alsoFailed);
            }
            throw failure;
        }
    }
}
