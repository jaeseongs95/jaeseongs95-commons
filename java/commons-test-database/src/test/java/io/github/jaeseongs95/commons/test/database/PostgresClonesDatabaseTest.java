// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.Test;
import org.slf4j.event.Level;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.LogCapture;

/**
 * Who owns a copied database. Each test names a database of its own as the base of the copies, so no other test and no other JVM makes or sweeps databases of these names. Two
 * {@link TestDatabases} stand for two JVMs: each holds its locks on sessions of its own, which is all the server knows of a JVM.
 */
@DatabaseTest
@VeridgerKind("INT")
class PostgresClonesDatabaseTest {
    private static final Pattern DATABASE = Pattern.compile("/([A-Za-z0-9_]+)(\\?.*)?$");

    /** A base database made for one test, dropped with everything copied beside it. */
    static final class Base implements AutoCloseable {
        private final Connection admin;
        private final @Untainted String name;
        final TestDatabaseSettings settings;

        Base(DatabaseLease probe) throws SQLException {
            TestDatabaseSettings named = TestDatabaseSettings.from(new LeaseTestProfile());
            name = plain(named.baseDatabase().orElseThrow() + "_swp_" + UUID.randomUUID().toString().substring(0, 8));
            settings = new TestDatabaseSettings(named.urlOf(name), named.user(), named.passwordFile(), named.driverPath(), named.applicationUser(), named.applicationPasswordFile());
            admin = TestSql.connect(probe.owner());
            execute("CREATE DATABASE " + name);
        }

        /** Names made here and names the server gave for them: letters, digits and underscores. */
        private static @Untainted String plain(String name) {
            if (!name.matches("[A-Za-z0-9_]+")) {
                throw new IllegalArgumentException("not a plain database name: " + name);
            }
            return name;
        }

        TestDatabases databases() {
            return new TestDatabases(new LeaseTestProfile(), settings);
        }

        void execute(@Untainted String sql) throws SQLException {
            try (Statement statement = admin.createStatement()) {
                statement.execute(sql);
            }
        }

        List<String> query(@Untainted String sql) throws SQLException {
            List<String> values = new ArrayList<>();
            try (Statement statement = admin.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
                while (rows.next()) {
                    values.add(rows.getString(1));
                }
            }
            return values;
        }

        void limitConnections(int limit) throws SQLException {
            execute("ALTER DATABASE " + name + " CONNECTION LIMIT " + limit);
        }

        String template() {
            String fingerprint = new LeaseTestProfile().schemaFingerprint(OptionalInt.empty()).orElseThrow();
            return name + "_tpl_" + HexFormat.of().formatHex(SessionLock.sha256(fingerprint), 0, 6);
        }

        List<String> oidOfTemplate() throws SQLException {
            return query("SELECT oid FROM pg_database WHERE datname = '" + plain(template()) + "'");
        }

        @Override
        public void close() throws SQLException {
            try (admin) {
                for (String database : query("SELECT datname FROM pg_database WHERE datname LIKE '" + name.replace("_", "!_") + "%' ESCAPE '!'")) {
                    // A test may have made one a template, which cannot be dropped.
                    execute("ALTER DATABASE " + plain(database) + " IS_TEMPLATE false");
                    execute("DROP DATABASE IF EXISTS " + plain(database) + " WITH (FORCE)");
                }
            }
        }
    }

    private static String databaseOf(DatabaseLease lease) {
        Matcher url = DATABASE.matcher(lease.config().jdbcUrl());
        assertTrue(url.find());
        return url.group(1);
    }

    @Test
    @VeridgerCase("CF-TC-INT-0040")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void theTemplateIsReusedByALaterRun(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe)) {
            try (TestDatabases first = base.databases()) {
                first.newDatabase().close();
            }
            List<String> built = base.oidOfTemplate();
            try (TestDatabases later = base.databases()) {
                later.newDatabase().close();
            }

            assertEquals(1, built.size());
            assertEquals(built, base.oidOfTemplate());
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0041")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aSweepDropsOnlyWhatNobodyHolds(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases one = base.databases(); TestDatabases other = base.databases(); DatabaseLease live = one.newDatabase()) {
            other.newDatabase().close();
            String orphan = base.name + "_c0000000000000001";
            String outdated = base.name + "_tpl_000000000000";
            base.execute("CREATE DATABASE " + Base.plain(orphan));
            base.execute("CREATE DATABASE " + Base.plain(outdated));

            List<String> dropped = other.sweep();

            assertTrue(dropped.contains(orphan), dropped.toString());
            assertTrue(dropped.contains(outdated), dropped.toString());
            assertFalse(dropped.contains(databaseOf(live)), dropped.toString());
            assertFalse(dropped.contains(base.template()), dropped.toString());
            assertDoesNotThrow(() -> TestSql.client(live.owner()).sql("SELECT COUNT(*) FROM " + LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE).query(Integer.class).single());
        }
    }

    @Test
    // TODO-CASE A template of a version above the newest, left by other code, is swept and does not stop a lease.
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aTemplateOfANewerVersionDoesNotStopALease(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases()) {
            String newer = base.name + "_tpv9_000000000000";
            base.execute("CREATE DATABASE " + Base.plain(newer));

            databases.newDatabase().close();

            assertTrue(base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(newer) + "'").isEmpty());
        }
    }

    @Test
    // TODO-CASE A left database that cannot be dropped is logged and stays; the others are dropped, a lease is still made, and what is dropped and built is logged.
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aDatabaseThatCannotBeDroppedKeepsNothingElseBack(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases(); LogCapture log = LogCapture.of(Level.INFO, PostgresClones.class)) {
            // The sweep goes by name: the one that cannot be dropped comes first. A template database cannot be dropped.
            String stuck = base.name + "_c0000000000000001";
            String orphan = base.name + "_c0000000000000002";
            base.execute("CREATE DATABASE " + Base.plain(stuck) + " IS_TEMPLATE true");
            base.execute("CREATE DATABASE " + Base.plain(orphan));

            databases.newDatabase().close();

            assertEquals(List.of(stuck), base.query("SELECT datname FROM pg_database WHERE datname IN ('" + Base.plain(stuck) + "', '" + Base.plain(orphan) + "')"));
            assertTrue(log.events().stream().anyMatch(event -> event.getLevel().toString().equals("WARN") && event.getFormattedMessage().contains(stuck)), log.messages().toString());
            assertTrue(log.messages().stream().anyMatch(message -> message.contains("dropped") && message.contains(orphan)), log.messages().toString());
            assertTrue(log.messages().stream().anyMatch(message -> message.contains("built") && message.contains(base.template())), log.messages().toString());
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0042")
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void closingALeaseDropsItsCopy(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases()) {
            DatabaseLease lease = databases.newDatabase();
            String copy = databaseOf(lease);
            lease.close();

            assertTrue(base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(copy) + "'").isEmpty());
        }
    }

    // TODO-CASE 청소는 지금 파일의 버전 템플릿은 두고 다른 파일의 버전 템플릿은 지움
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aSweepKeepsTheCurrentTemplateOfAVersion(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases()) {
            databases.newDatabaseAt(1).close();
            List<String> current = base.query("SELECT datname FROM pg_database WHERE datname LIKE '" + base.name.replace("_", "!_") + "!_tpv1!_%' ESCAPE '!'");
            String outdated = base.name + "_tpv1_000000000000";
            base.execute("CREATE DATABASE " + Base.plain(outdated));

            List<String> dropped = databases.sweep();

            assertEquals(1, current.size());
            assertTrue(dropped.contains(outdated), dropped.toString());
            assertFalse(dropped.contains(current.getFirst()), dropped.toString());
        }
    }

    // TODO-CASE 빈 DB의 인코딩과 로케일은 기본 DB와 같음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void anEmptyDatabaseHasTheEncodingAndLocaleOfTheBase(DatabaseLease probe) throws SQLException {
        String locale = "SELECT pg_encoding_to_char(encoding) || '/' || datcollate || '/' || datctype || '/' || datlocprovider FROM pg_database WHERE datname = '";
        try (Base base = new Base(probe); TestDatabases databases = base.databases(); DatabaseLease lease = databases.newEmptyDatabase()) {
            assertEquals(base.query(locale + base.name + "'"), base.query(locale + Base.plain(databaseOf(lease)) + "'"));
        }
    }
}
