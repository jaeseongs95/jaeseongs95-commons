// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.h2.api.ErrorCode;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/**
 * What the runner does when something else happens between two of its statements, on a real H2 database: another connection acts just before the statement named, so the failure the
 * runner meets is the database's own. H2 commits at each DDL statement, like MariaDB. Two runners that wait for one another on a server database and the lost answer of a commit
 * need such a database and are not covered here.
 */
@VeridgerKind("MIG")
class HistoryMigratorTest {
    private static final MigrationTarget TARGET = new MigrationTarget("app", "history", "db/main");
    private static final MigrationScript SCRIPT = script("CREATE TABLE app.t (id INTEGER)");

    private final HistoryMigrator migrator = new HistoryMigrator(Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC), "Example", Set.of());
    private final String name = UUID.randomUUID().toString();
    private EmbeddedDatabase database;
    private Connection other;
    private JdbcClient onOther;

    @BeforeEach
    void openDatabase() throws SQLException {
        database = new EmbeddedDatabaseBuilder().setName(name).setType(EmbeddedDatabaseType.H2).build();
        other = database.getConnection();
        onOther = JdbcClient.create(new SingleConnectionDataSource(other, true));
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        other.close();
        database.shutdown();
    }

    private static MigrationScript script(String sql) {
        byte[] bytes = sql.getBytes(StandardCharsets.UTF_8);
        return new MigrationScript(1, "V1__init.sql", bytes, Digests.sha256Hex(bytes), "");
    }

    @FunctionalInterface
    private interface Before {
        void statement(String sql) throws SQLException;
    }

    /** The real object, with {@code before} told the text of each statement it is about to run. */
    private static <T> T watched(Class<T> type, T real, Before before) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (_, method, args) -> {
            if (args != null && args[0] instanceof String sql && List.of("prepareStatement", "execute", "executeQuery").contains(method.getName())) {
                before.statement(sql);
            }
            try {
                Object result = method.invoke(real, args);
                return method.getName().equals("createStatement") ? watched(Statement.class, (Statement) result, before) : result;
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }));
    }

    private int run(List<MigrationScript> scripts, Before before) throws SQLException {
        try (Connection connection = database.getConnection()) {
            return migrator.run(watched(Connection.class, connection, before), TARGET, scripts);
        }
    }

    private List<String> texts(String query) {
        return onOther.sql(query).query(String.class).list();
    }

    private List<String> attempts() {
        return texts("SELECT version || '/' || attempt || ' ' || outcome FROM app.history ORDER BY version, attempt");
    }

    private List<String> madeTables() {
        return texts("SELECT LOWER(table_name) FROM information_schema.tables WHERE LOWER(table_schema) = 'app' AND LOWER(table_name) NOT IN ('history', 'history_progress')");
    }

    /** Two servers that start at once both find no history; the one whose statement comes second finds it made and goes on. */
    @ParameterizedTest
    @ValueSource(strings = {"CREATE SCHEMA", "CREATE TABLE app.history"})
    void aHistoryThatAnotherRunnerMakesFirstIsUsed(String statement) throws SQLException {
        AtomicBoolean made = new AtomicBoolean();
        int applied = run(List.of(SCRIPT), sql -> {
            if (sql.startsWith(statement) && made.compareAndSet(false, true)) {
                migrator.run(other, TARGET, List.of());
                other.setAutoCommit(true);
            }
        });
        assertTrue(made.get(), "the other runner came between");
        assertEquals(1, applied);
        assertEquals(List.of("1/1 SUCCEEDED"), attempts());
    }

    /** The database's own refusal is told, not taken for a runner that came first. */
    @Test
    void anAccountThatMayNotMakeTheSchemaIsToldSoByTheDatabase() throws SQLException {
        onOther.sql("CREATE USER plain PASSWORD 'plain'").update();
        // Not through the embedded database: its URL sets DB_CLOSE_DELAY, which H2 lets only an administrator do, so that connect itself would be refused.
        JdbcDataSource withoutSettings = new JdbcDataSource();
        withoutSettings.setURL("jdbc:h2:mem:" + name);
        try (Connection plain = withoutSettings.getConnection("plain", "plain")) {
            assertEquals(ErrorCode.ADMIN_RIGHTS_REQUIRED, assertThrows(SQLException.class, () -> migrator.run(plain, TARGET, List.of(SCRIPT))).getErrorCode());
        }
    }

    /** The other runner took the number first and failed, or applied another text under it: this one neither applies its script nor counts it as applied. */
    @ParameterizedTest
    @CsvSource({"FAILED, true", "SUCCEEDED, false"})
    void aNumberThatAnotherRunnerTookWithoutApplyingThisScriptStopsTheRun(String outcome, boolean sameText) {
        String digest = sameText ? SCRIPT.digest() : Digests.sha256Hex("another text");
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> run(List.of(SCRIPT), sql -> {
            if (sql.startsWith("INSERT INTO app.history")) {
                onOther.sql("INSERT INTO app.history (version, attempt, script, digest, applied_at, outcome) VALUES (1, 1, 'V1__init.sql', ?, TIMESTAMP '2026-06-01 10:00:00', ?)")
                        .params(digest, outcome).update();
            }
        })).code());
        assertEquals(List.of("1/1 " + outcome), attempts());
        assertEquals(List.of(), madeTables());
    }

    /** What the other runner did cannot be read: that is a failure and not "applied by another". */
    @Test
    void aHistoryThatCannotBeReadAfterALostNumberIsAFailure() {
        AtomicBoolean lost = new AtomicBoolean();
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> run(List.of(SCRIPT), sql -> {
            if (sql.startsWith("INSERT INTO app.history")) {
                migrator.run(other, TARGET, List.of(SCRIPT));
                lost.set(true);
            } else if (lost.get() && sql.contains("FROM app.history")) {
                throw new SQLException("connection lost", "08006");
            }
        })).code());
    }

    /** A statement of the runner's own that the database refuses is told with the runner's code, which the adapters turn into their own failure, and applies nothing. */
    @ParameterizedTest
    @ValueSource(strings = {"FROM app.history", "INSERT INTO app.history"})
    void aHistoryThatCannotBeReadOrClaimedIsAFailureOfTheRun(String statement) {
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> run(List.of(SCRIPT), sql -> {
            if (sql.contains(statement)) {
                throw new SQLException("connection lost", "08006");
            }
        })).code());
        assertEquals(List.of(), attempts());
        assertEquals(List.of(), madeTables());
    }

    /** A database of which the driver gives another product name, so the runner treats its DDL as that product's. */
    private int runAsPostgres(List<MigrationScript> scripts) throws SQLException {
        try (Connection real = database.getConnection()) {
            Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                if (method.getName().equals("getMetaData")) {
                    DatabaseMetaData metadata = real.getMetaData();
                    return Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class}, (_, asked, parameters) ->
                            asked.getName().equals("getDatabaseProductName") ? "PostgreSQL" : invoke(metadata, asked, parameters));
                }
                return invoke(real, method, args);
            });
            return migrator.run(connection, TARGET, scripts);
        }
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    /**
     * Refuses the first statement that starts with {@code start}, as a database that stops there does. Case is ignored: the runner spells a column it changes as the catalog stores
     * it (SchemaMetadata.stored: upper case on H2), not as the script wrote it.
     */
    private static Before failingOnceAt(String start) {
        AtomicBoolean failed = new AtomicBoolean();
        return sql -> {
            if (sql.regionMatches(true, 0, start, 0, start.length()) && failed.compareAndSet(false, true)) {
                throw new SQLException("stopped here", "42000");
            }
        };
    }

    private static final MigrationScript STEPS = script("CREATE TABLE app.a (id INTEGER); INSERT INTO app.a (id) VALUES (1); CREATE TABLE app.b (id INTEGER);");

    /** H2 commits at each CREATE TABLE: the finished statements are counted, and the next start goes on after them, so the row is inserted once and no table is made twice. */
    @Test
    @VeridgerCase("CF-TC-MIG-0001")
    void anAttemptThatStoppedIsGoneOnWithAfterItsLastFinishedStatement() throws SQLException {
        Before stop = failingOnceAt("CREATE TABLE app.b");
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> run(List.of(STEPS), stop)).code());
        assertEquals(List.of("1/1 FAILED"), attempts());
        assertEquals(List.of("a"), madeTables());

        assertEquals(1, run(List.of(STEPS), _ -> { }));

        assertEquals(List.of("1/1 FAILED", "1/2 SUCCEEDED"), attempts());
        assertEquals(List.of("1"), texts("SELECT id FROM app.a"));
        assertEquals(List.of("a", "b"), madeTables().stream().sorted().toList());
    }

    /** Each removed column is a statement of its own: the one that is gone is not named again. */
    @Test
    void aRemovalOfColumnsThatStoppedBetweenThemGoesOnWithTheRest() throws SQLException {
        MigrationScript drops = script("CREATE TABLE app.t (a INTEGER, b INTEGER, c INTEGER); ALTER TABLE app.t DROP COLUMN a, DROP COLUMN b;");
        Before stop = failingOnceAt("ALTER TABLE app.t DROP COLUMN b");
        assertThrows(MigrationException.class, () -> run(List.of(drops), stop));

        assertEquals(1, run(List.of(drops), _ -> { }));

        assertEquals(List.of("c"), texts("SELECT LOWER(column_name) FROM information_schema.columns WHERE LOWER(table_name) = 't'"));
    }

    /** Finished statements cannot be matched with another text: the run stops before anything, and adds no attempt. */
    @Test
    void aScriptThatChangedAfterItStoppedPartWayIsRefused() {
        assertThrows(MigrationException.class, () -> run(List.of(STEPS), failingOnceAt("CREATE TABLE app.b")));

        MigrationException refused = assertThrows(MigrationException.class, () -> run(List.of(SCRIPT), _ -> { }));

        assertEquals(MigrationCode.PARTIAL_CHANGED, refused.code());
        assertTrue(refused.getMessage().contains("2 of its statements"), refused.getMessage());
        assertTrue(refused.getMessage().contains("the version of Example that began"), refused.getMessage());
        assertEquals(List.of("1/1 FAILED"), attempts());
        assertEquals(List.of("a"), madeTables());
    }

    /** A script of which no statement is finished may have been fixed: it starts from the beginning. */
    @Test
    void aScriptThatStoppedAtItsFirstStatementMayChange() throws SQLException {
        assertThrows(MigrationException.class, () -> run(List.of(script("INSERT INTO app.no_such_table (id) VALUES (1)")), _ -> { }));
        assertEquals(1, run(List.of(SCRIPT), _ -> { }));
        assertEquals(List.of("1/1 FAILED", "1/2 SUCCEEDED"), attempts());
    }

    /** Where the DDL is part of the transaction nothing is counted: the runner makes no table for it, and the next attempt starts the script again. */
    @Test
    void aProductWithTransactionalDdlKeepsNoStatementProgress() throws SQLException {
        MigrationScript broken = script("INSERT INTO app.no_such_table (id) VALUES (1)");
        assertThrows(MigrationException.class, () -> runAsPostgres(List.of(broken)));
        assertEquals(1, runAsPostgres(List.of(SCRIPT)));
        assertEquals(List.of("1/1 FAILED", "1/2 SUCCEEDED"), attempts());
        assertEquals(List.of("history", "t"),
                texts("SELECT LOWER(table_name) FROM information_schema.tables WHERE LOWER(table_schema) = 'app' ORDER BY 1"));
    }

    /** The statement that takes the time of the attempt has to be in the script exactly once; otherwise the script is not the one the adapter was written for, and nothing is tried. */
    @ParameterizedTest
    @ValueSource(strings = {"CREATE TABLE app.t (id INTEGER);", "INSERT INTO app.t VALUES (1); INSERT INTO app.t VALUES (1);"})
    void aScriptWithoutTheOneStatementToBindIsRefusedBeforeAnAttempt(String sql) throws SQLException {
        HistoryMigrator.TimestampBinding binding = new HistoryMigrator.TimestampBinding("INSERT INTO app.t VALUES (1);", "INSERT INTO app.t VALUES (?)");
        try (Connection connection = database.getConnection()) {
            List<MigrationScript> scripts = List.of(script(sql));
            assertEquals(MigrationCode.CHANGED,
                    assertThrows(MigrationException.class, () -> migrator.run(connection, TARGET, scripts, _ -> List.of(binding))).code());
        }
        assertEquals(List.of(), attempts());
    }

    /**
     * Statements that are bound one after the other leave only a line break, or a comment, between them: that text holds no statement and the script applies, each bound statement
     * with the time of the attempt.
     */
    @ParameterizedTest
    @ValueSource(strings = {"\n", "\n-- the next row\n"})
    void boundStatementsWithNoStatementBetweenThemApply(String between) throws SQLException {
        String first = "INSERT INTO app.t (id, at) VALUES (1, CURRENT_TIMESTAMP);";
        String second = "INSERT INTO app.t (id, at) VALUES (2, CURRENT_TIMESTAMP);";
        List<HistoryMigrator.TimestampBinding> bindings = List.of(
                new HistoryMigrator.TimestampBinding(first, "INSERT INTO app.t (id, at) VALUES (1, ?)"),
                new HistoryMigrator.TimestampBinding(second, "INSERT INTO app.t (id, at) VALUES (2, ?)"));
        MigrationScript adjacent = script("CREATE TABLE app.t (id INTEGER, at TIMESTAMP);\n" + first + between + second + "\n");
        try (Connection connection = database.getConnection()) {
            assertEquals(1, migrator.run(connection, TARGET, List.of(adjacent), _ -> bindings));
        }
        assertEquals(List.of("1/1 SUCCEEDED"), attempts());
        assertEquals(List.of("1 2026-06-01 10:00:00", "2 2026-06-01 10:00:00"), texts("SELECT id || ' ' || FORMATDATETIME(at, 'yyyy-MM-dd HH:mm:ss') FROM app.t ORDER BY id"));
    }
}
