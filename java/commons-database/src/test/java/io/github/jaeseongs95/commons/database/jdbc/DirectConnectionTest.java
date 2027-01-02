// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.crypto.LocalPrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;

/** Connections from settings of the caller's own: the URL check the caller names and the schema of every connection, on H2 in memory. */
@VeridgerKind("UNIT")
class DirectConnectionTest {
    /** A database of its own for each call: it lives while a connection to it is open. */
    private static String url() {
        return "jdbc:h2:mem:direct_" + UUID.randomUUID();
    }

    private static ConnectionSettings settings(String url, String schema) {
        return new ConnectionSettings(url, "sa", () -> new char[0], schema, new Properties());
    }

    private static DataSourceFactory factory(JdbcDrivers drivers) {
        return new DataSourceFactory(drivers, Isolation.DEFAULT, new LocalPrivateStorage(new OwnerOnly(AccessPolicy.ownedBy(() -> "nobody", AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING), LocalPrivateStorage.ReadCheck.NONE, 1024),
                new DataSourceFactory.PoolSettings("direct-pool", Duration.ofSeconds(2), Duration.ofSeconds(10)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0341")
    void theNamedUrlCheckIsAsked(@TempDir Path folder) {
        try (JdbcDrivers drivers = new JdbcDrivers("direct", JarCopier.temporaryFiles())) {
            UrlCheck strict = UrlCheck.of(DatabaseConnectionConfig.TlsPolicy.VERIFY_FULL, Set.of());
            ConnectionSettings plain = settings("jdbc:postgresql://db.example.test:5432/app", null);

            DatabaseException refused = assertThrows(DatabaseException.class, () -> factory(drivers).direct(new org.h2.Driver(), plain, strict));

            assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, refused.code());
            assertDoesNotThrow(() -> factory(drivers).direct(new org.h2.Driver(), settings(url(), null), UrlCheck.none()));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0342")
    void theSchemaIsSetOnEveryConnectionAndKeptThroughARollback() throws SQLException {
        String url = url();
        try (JdbcDrivers drivers = new JdbcDrivers("direct", JarCopier.temporaryFiles());
                Connection keeper = new org.h2.Driver().connect(url, credentials())) {
            keeper.createStatement().execute("CREATE SCHEMA app_data");
            DataSource source = factory(drivers).direct(new org.h2.Driver(), settings(url, "app_data"), UrlCheck.none());
            try (Connection connection = source.getConnection()) {
                connection.setAutoCommit(false);
                connection.rollback();

                assertEquals("APP_DATA", connection.getSchema().toUpperCase(Locale.ROOT));
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0343")
    void aSchemaTheDriverWouldIgnoreIsRefused() {
        try (JdbcDrivers drivers = new JdbcDrivers("direct", JarCopier.temporaryFiles())) {
            for (DatabaseProduct product : DatabaseProduct.values()) {
                if (product.dialect().setsSessionSchema()) {
                    continue;
                }
                String url = product == DatabaseProduct.SQLSERVER ? "jdbc:sqlserver://127.0.0.1;databaseName=app"
                        : "jdbc:" + product.name().toLowerCase(Locale.ROOT) + "://127.0.0.1/app";
                DatabaseException refused = assertThrows(DatabaseException.class,
                        () -> factory(drivers).direct(new AnyUrlDriver(), settings(url, "app"), UrlCheck.none()));
                assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, refused.code(), url);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0344")
    void aPoolOfTheCallersSettingsLendsConnectionsWithoutAutoCommit() throws SQLException {
        try (JdbcDrivers drivers = new JdbcDrivers("direct", JarCopier.temporaryFiles());
                var pool = factory(drivers).create(new org.h2.Driver(), settings(url(), null), UrlCheck.none(), 1, DataSourceFactory.PoolOptions.defaults());
                Connection connection = pool.getConnection()) {
            assertFalse(connection.getAutoCommit());
        }
    }

    private static Properties credentials() {
        Properties properties = new Properties();
        properties.setProperty("user", "sa");
        properties.setProperty("password", "");
        return properties;
    }

    /** A driver that takes every URL and is never asked for a connection. */
    private static final class AnyUrlDriver extends org.h2.Driver {
        @Override
        public boolean acceptsURL(String url) {
            return true;
        }
    }
}
