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
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * Who owns a copied database. Each test names a database of its own as the base of the copies, so no other test and no other JVM makes or sweeps databases of these names. Two
 * {@link TestDatabases} stand for two JVMs: each holds its locks on sessions of its own, which is all the server knows of a JVM.
 */
@DatabaseTest
@VeridgerKind("INT")
class PostgresClonesDatabaseTest {
    private static final Pattern DATABASE = Pattern.compile("/([A-Za-z0-9_]+)(\\?.*)?$");

    /** A base database made for one test, dropped with everything copied beside it. */
    private static final class Base implements AutoCloseable {
        private final Connection admin;
        private final @Untainted String name;
        private final TestDatabaseSettings settings;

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

    // TODO-CASE a template with the fingerprint of the schema is reused by a later run
    @Test
    void theTemplateIsReusedByALaterRun(DatabaseLease probe) throws SQLException {
        if (probe.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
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

    // TODO-CASE a sweep drops what nobody holds and neither another JVM's leased database nor the current template
    @Test
    void aSweepDropsOnlyWhatNobodyHolds(DatabaseLease probe) throws SQLException {
        if (probe.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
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

    // TODO-CASE a closed lease's database is dropped
    @Test
    void closingALeaseDropsItsCopy(DatabaseLease probe) throws SQLException {
        if (probe.product() != DatabaseProduct.POSTGRESQL) {
            return;
        }
        try (Base base = new Base(probe); TestDatabases databases = base.databases()) {
            DatabaseLease lease = databases.newDatabase();
            String copy = databaseOf(lease);
            lease.close();

            assertTrue(base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(copy) + "'").isEmpty());
        }
    }
}
