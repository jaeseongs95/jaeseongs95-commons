// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseProduct;

/** Connections from settings of the caller's own: the URL check the caller names, the account and the schema support, on H2 in memory. */
@VeridgerKind("UNIT")
class DirectConnectionTest {
    /** A database of its own for each call: it lives while a connection to it is open. */
    private static String url() {
        return "jdbc:h2:mem:direct_" + UUID.randomUUID();
    }

    private static ConnectionSettings settings(String url, @Nullable String schema) {
        return new ConnectionSettings(url, "sa", () -> new char[0], schema, new Properties());
    }

    private static DataSourceFactory factory() {
        return new DataSourceFactory(Isolation.DEFAULT, new DataSourceFactory.PoolSettings("direct-pool", Duration.ofSeconds(2), Duration.ofSeconds(10)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0341")
    void theNamedUrlCheckIsAsked() {
        UrlCheck strict = UrlCheck.of(DatabaseConnectionConfig.TlsPolicy.VERIFY_FULL, Set.of());
        ConnectionSettings plain = settings("jdbc:postgresql://db.example.test:5432/app", null);

        DatabaseException refused = assertThrows(DatabaseException.class, () -> factory().direct(new org.h2.Driver(), plain, strict));

        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, refused.code());
        assertDoesNotThrow(() -> factory().direct(new org.h2.Driver(), settings(url(), null), UrlCheck.none()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0343")
    void aSchemaTheDriverWouldIgnoreIsRefused() {
        EnumSet<DatabaseProduct> ignoring = EnumSet.noneOf(DatabaseProduct.class);
        for (DatabaseProduct product : DatabaseProduct.values()) {
            if (product.dialect().setsSessionSchema()) {
                continue;
            }
            String url = product == DatabaseProduct.SQLSERVER ? "jdbc:sqlserver://127.0.0.1;databaseName=app"
                    : "jdbc:" + product.name().toLowerCase(Locale.ROOT) + "://127.0.0.1/app";
            DatabaseException refused = assertThrows(DatabaseException.class,
                    () -> factory().direct(new AnyUrlDriver(), settings(url, "app"), UrlCheck.none()));
            assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, refused.code(), url);
            ignoring.add(product);
        }
        assertEquals(EnumSet.of(DatabaseProduct.MARIADB, DatabaseProduct.MYSQL, DatabaseProduct.SQLSERVER), ignoring);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0344")
    void aPoolOfTheCallersSettingsLendsConnectionsWithoutAutoCommit() throws SQLException {
        try (var pool = factory().create(new org.h2.Driver(), settings(url(), null), UrlCheck.none(), 1, DataSourceFactory.PoolOptions.defaults());
                Connection connection = pool.getConnection()) {
            assertFalse(connection.getAutoCommit());
        }
    }

    // TODO-CASE 비밀번호가 없으면 드라이버에 password 속성을 주지 않고 extra의 기본값 사슬은 전달
    @Test
    void noPasswordPropertyWithoutAPasswordAndTheDefaultsOfTheExtraPropertiesReachTheDriver() throws SQLException {
        Properties defaults = new Properties();
        defaults.setProperty("fromDefaults", "default");
        defaults.setProperty("overridden", "default");
        Properties extra = new Properties(defaults);
        extra.setProperty("overridden", "own");
        ConnectionSettings account = new ConnectionSettings(url(), "sa", () -> null, null, extra);
        RecordingDriver driver = new RecordingDriver();

        try (Connection connection = factory().direct(driver, account, UrlCheck.none()).getConnection()) {
            assertFalse(connection.isClosed());
        }

        assertFalse(driver.seen.containsKey("password"));
        assertEquals("sa", driver.seen.get("user"));
        assertEquals("default", driver.seen.get("fromDefaults"));
        assertEquals("own", driver.seen.get("overridden"));
    }

    /** Keeps the properties it was asked to connect with, and connects with an account of its own. */
    private static final class RecordingDriver extends org.h2.Driver {
        private final Properties seen = new Properties();

        @Override
        public Connection connect(String url, Properties info) throws SQLException {
            seen.putAll(info);
            Properties own = new Properties();
            own.setProperty("user", "sa");
            own.setProperty("password", "");
            return super.connect(url, own);
        }
    }

    /** A driver that takes every URL and is never asked for a connection. */
    private static final class AnyUrlDriver extends org.h2.Driver {
        @Override
        public boolean acceptsURL(String url) {
            return true;
        }
    }
}
