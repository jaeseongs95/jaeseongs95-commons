// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.Test;
import org.slf4j.event.Level;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.LogCapture;
import io.github.jaeseongs95.commons.test.Parallel;

/**
 * Who owns a copied database. Each test names a database of its own as the base of the copies, so no other test and no other JVM makes or sweeps databases of these names. Two
 * {@link TestDatabases} stand for two JVMs: each holds its locks on sessions of its own, which is all the server knows of a JVM.
 */
@DatabaseTest
@VeridgerKind("INT")
class PostgresClonesDatabaseTest {
    private static final Pattern DATABASE = Pattern.compile("/([A-Za-z0-9_]+)(\\?.*)?$");
    private static final Pattern PLAIN = Pattern.compile("[A-Za-z0-9_]+");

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
            if (!PLAIN.matcher(name).matches()) {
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

        /** Room for the account's own connections that make the copies, and for no lease beside them. */
        void limitToFiveConnections() throws SQLException {
            execute("ALTER DATABASE " + name + " CONNECTION LIMIT 5");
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

    // TODO-CASE keepCopy의 사본은 원본의 행을 가지며 닫기와 청소 뒤에도 남고 접속 권한은 다른 사본과 같음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aKeptCopyHoldsTheRowsAndNothingDropsIt(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases other = base.databases()) {
            String kept = base.name + "_kept";
            try (TestDatabases databases = base.databases(); DatabaseLease source = databases.newDatabase()) {
                TestSql.client(source.owner()).sql("INSERT INTO " + LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE + " (id, amount) VALUES (1, 0)").update();
                assertTrue(assertThrows(IllegalStateException.class, () -> databases.keepCopy(source, kept)).getMessage().contains("open pool"));
                source.closePools();

                databases.keepCopy(source, kept);
            }

            assertFalse(other.sweep().contains(kept));
            assertEquals(List.of(kept), base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(kept) + "'"));
            assertEquals(List.of("0"), base.query("SELECT COUNT(*) FROM pg_database d, aclexplode(COALESCE(d.datacl, acldefault('d', d.datdba))) a WHERE d.datname = '"
                    + Base.plain(kept) + "' AND a.grantee = 0 AND a.privilege_type = 'CONNECT'"));
            TestDatabaseSettings named = base.settings;
            TestDatabaseSettings ofTheCopy = new TestDatabaseSettings(named.urlOf(kept), named.user(), named.passwordFile(), named.driverPath(), named.applicationUser(),
                    named.applicationPasswordFile());
            try (TestDatabases reading = new TestDatabases(new LeaseTestProfile(), ofTheCopy);
                    Connection connection = reading.factory().direct(reading.config(ofTheCopy.url(), 1)).getConnection();
                    Statement statement = connection.createStatement();
                    ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM " + LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE)) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
            }
        }
    }

    // TODO-CASE keepCopy는 있는 DB 이름이면 실패하고 그 DB를 건드리지 않음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aNameTheServerHasIsNotTaken(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases(); DatabaseLease source = databases.newDatabase()) {
            String existing = base.name + "_kept";
            base.execute("CREATE DATABASE " + Base.plain(existing));
            String query = "SELECT oid || ' ' || COALESCE(datacl::text, '') FROM pg_database WHERE datname = '" + Base.plain(existing) + "'";
            List<String> before = base.query(query);

            assertThrows(IllegalStateException.class, () -> databases.keepCopy(source, existing));

            assertEquals(before, base.query(query));
        }
    }

    // TODO-CASE keepCopy는 청소가 지우는 모양의 이름과 식별자가 아닌 이름을 거절함
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aNameThatASweepWouldTakeIsRefused(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases(); DatabaseLease source = databases.newDatabase()) {
            for (String refused : List.of(base.name + "_c0000000000000001", "another_tpl_000000000000", "another_tpv2_000000000000", "another_tpr_000000000000v1",
                    "with-a-dash", "quo\"ted", "", "n".repeat(64))) {
                assertThrows(IllegalArgumentException.class, () -> databases.keepCopy(source, refused), refused);
            }
            assertEquals(List.of(), base.query("SELECT datname FROM pg_database WHERE datname IN ('another_tpl_000000000000', 'with-a-dash')"));
        }
    }

    // TODO-CASE copyOfKept의 임대는 남긴 DB의 행을 가지며 임대에 쓴 것과 닫기는 남긴 DB를 바꾸지 않음
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aKeptDatabaseIsLentAsACopyThatLeavesItAsItIs(DatabaseLease probe) throws SQLException {
        String table = LeaseTestProfile.SCHEMA + "." + LeaseTestProfile.FIRST_TABLE;
        try (Base base = new Base(probe)) {
            String kept = base.name + "_kept";
            try (TestDatabases databases = base.databases(); DatabaseLease source = databases.newDatabase()) {
                TestSql.client(source.owner()).sql("INSERT INTO " + table + " (id, amount) VALUES (1, 0)").update();
                source.closePools();
                databases.keepCopy(source, kept);
            }

            try (TestDatabases databases = base.databases()) {
                String lent;
                try (DatabaseLease copy = databases.copyOfKept(kept)) {
                    lent = databaseOf(copy);
                    assertNotEquals(kept, lent);
                    assertEquals(1, TestSql.client(copy.owner()).sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single());
                    TestSql.client(copy.owner()).sql("INSERT INTO " + table + " (id, amount) VALUES (2, 0)").update();
                }
                assertTrue(base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(lent) + "'").isEmpty());
                try (DatabaseLease again = databases.copyOfKept(kept)) {
                    assertEquals(1, TestSql.client(again.owner()).sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single());
                }
            }
            assertEquals(List.of(kept), base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(kept) + "'"));
        }
    }

    // TODO-CASE copyOfKept는 없는 이름과 누가 접속 중인 원본을 이름을 적어 거절하고 원본을 두며, keepCopy가 거절하는 이름을 거절함
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void aKeptDatabaseThatCannotBeCopiedIsNamed(DatabaseLease probe) throws SQLException {
        try (Base base = new Base(probe); TestDatabases databases = base.databases()) {
            String missing = base.name + "_none";
            String refusal = assertThrows(IllegalStateException.class, () -> databases.copyOfKept(missing)).getMessage();
            assertTrue(refusal.contains(missing), refusal);

            String used = base.name + "_used";
            base.execute("CREATE DATABASE " + Base.plain(used));
            try (Connection open = databases.factory().direct(databases.config(base.settings.urlOf(used), 1)).getConnection()) {
                String busy = assertThrows(IllegalStateException.class, () -> databases.copyOfKept(used)).getMessage();
                assertTrue(busy.contains(used), busy);
                assertTrue(open.isValid(0));
            }
            assertEquals(List.of(used), base.query("SELECT datname FROM pg_database WHERE datname = '" + Base.plain(used) + "'"));

            for (String refused : List.of(base.name + "_c0000000000000001", "another_tpl_000000000000", "with-a-dash", "quo\"ted", "", "n".repeat(64))) {
                assertThrows(IllegalArgumentException.class, () -> databases.copyOfKept(refused), refused);
            }
        }
    }

    // TODO-CASE 두 청소가 겹쳐도 서로 실패하지 않고 남은 DB를 하나도 빠짐없이 한 번씩만 지움
    @Test
    @EnabledOnDatabase(value = DatabaseProduct.POSTGRESQL, reason = "only PostgreSQL copies databases")
    void twoSweepsAtOnceDoNotFailEachOther(DatabaseLease probe) throws SQLException, InterruptedException {
        try (Base base = new Base(probe); TestDatabases one = base.databases(); TestDatabases other = base.databases();
                LogCapture log = LogCapture.of(Level.WARN, PostgresClones.class)) {
            // The first sweep of each also decides how it leases; it is made before there is anything to drop.
            one.sweep();
            other.sweep();
            List<String> orphans = new ArrayList<>();
            for (int i = 1; i <= 8; i++) {
                String orphan = base.name + "_c000000000000000" + i;
                base.execute("CREATE DATABASE " + Base.plain(orphan));
                orphans.add(orphan);
            }

            List<Callable<List<String>>> sweeps = List.of(one::sweep, other::sweep);
            List<String> dropped = Parallel.values(Parallel.all(sweeps, Duration.ofSeconds(120))).stream()
                    .flatMap(names -> Objects.requireNonNull(names).stream()).sorted().toList();

            assertEquals(orphans, dropped);
            assertTrue(base.query("SELECT datname FROM pg_database WHERE datname LIKE '" + base.name.replace("_", "!_") + "!_c%' ESCAPE '!'").isEmpty());
            assertTrue(log.messages().stream().noneMatch(message -> message.contains(base.name)), log.messages().toString());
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
