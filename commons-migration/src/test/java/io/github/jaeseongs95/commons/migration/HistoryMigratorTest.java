// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * What the runner does when something else happens between two of its statements, on a real H2 database: another connection acts just before the statement named, so the failure the
 * runner meets is the database's own. H2 commits at each DDL statement, like MariaDB. Two runners that wait for one another on a server database and the lost answer of a commit
 * need such a database and are not covered here.
 */
@VeridgerKind("MIG")
class HistoryMigratorTest {
    private static final MigrationTarget TARGET = new MigrationTarget("app", "history", "db/main");
    private static final MigrationScript SCRIPT = script("CREATE TABLE app.t (id INTEGER)");

    private final HistoryMigrator migrator = new HistoryMigrator(Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC), "Example");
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

    @Test
    void stepwiseCrashResumeOnSetNotNullCompletesCleanly() throws SQLException {
        MigrationScript notNullScript = script("""
                CREATE TABLE app.nn (id INTEGER PRIMARY KEY, note VARCHAR(20));
                INSERT INTO app.nn (id, note) VALUES (1, 'ok');
                ALTER TABLE app.nn ALTER COLUMN note SET NOT NULL;
                INSERT INTO app.nn (id, note) VALUES (2, 'after');
                """);
        Before stop = failingOnceAt("ALTER TABLE app.nn ALTER COLUMN NOTE SET NOT NULL");
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> run(List.of(notNullScript), stop)).code());
        assertEquals(1, run(List.of(notNullScript), _ -> { }));
        assertEquals(List.of("1/1 FAILED", "1/2 SUCCEEDED"), attempts());
        assertEquals(List.of("1 ok", "2 after"), texts("SELECT id || ' ' || note FROM app.nn ORDER BY id"));
    }

    @Test
    void stepwiseUnterminatedMultilineStatementWithTrailingLineCommentApplies() throws SQLException {
        MigrationScript trailingComment = script(
                "CREATE TABLE app.tc (id INTEGER PRIMARY KEY);\nINSERT INTO app.tc (id)\nVALUES (1)\n-- trailing comment without semicolon");
        assertEquals(1, run(List.of(trailingComment), _ -> { }));
        assertEquals(List.of("1"), texts("SELECT id FROM app.tc"));
    }

    @Test
    void customScriptExecutorAndClaimCheckHooksWorkAsContracted() throws SQLException {
        AtomicBoolean ranCustom = new AtomicBoolean();
        try (Connection conn = database.getConnection()) {
            int applied = migrator.run(conn, TARGET, List.of(SCRIPT), _ -> List.of(), (_, _, _) -> { },
                    (_, _, _, run) -> {
                        ranCustom.set(true);
                        run.statements("CREATE TABLE app.custom_tbl (id INTEGER);");
                        return true;
                    });
            assertEquals(1, applied);
        }
        assertTrue(ranCustom.get());
        assertEquals(List.of("custom_tbl"), madeTables());

        // ClaimCheck returning true confirms winning completion; returning false fails.
        MigrationScript v2 = new MigrationScript(2, "V2__second.sql", "CREATE TABLE app.v2 (id INTEGER);".getBytes(StandardCharsets.UTF_8),
                Digests.sha256Hex("CREATE TABLE app.v2 (id INTEGER);"), "");
        AtomicBoolean raceTriggered = new AtomicBoolean();
        try (Connection conn = database.getConnection()) {
            Connection watchedConn = watched(Connection.class, conn, sql -> {
                if (sql.startsWith("INSERT INTO app.history") && raceTriggered.compareAndSet(false, true)) {
                    onOther.sql("INSERT INTO app.history (version, attempt, script, digest, applied_at, outcome) VALUES (2, 1, 'V2__second.sql', ?, TIMESTAMP '2026-06-01 10:00:00', 'FAILED')")
                            .param(v2.digest()).update();
                }
            });
            int applied = migrator.run(watchedConn, TARGET, List.of(SCRIPT, v2), _ -> List.of(), (_, _, _) -> { },
                    (_, _, _, _) -> false, (_, _, _, _) -> Optional.of(true));
            assertEquals(0, applied);
        }

        // ClaimCheck returning false stops the run.
        AtomicBoolean raceAgain = new AtomicBoolean();
        try (Connection conn = database.getConnection()) {
            Connection watchedConn = watched(Connection.class, conn, sql -> {
                if (sql.startsWith("INSERT INTO app.history") && raceAgain.compareAndSet(false, true)) {
                    onOther.sql("INSERT INTO app.history (version, attempt, script, digest, applied_at, outcome) VALUES (2, 2, 'V2__second.sql', ?, TIMESTAMP '2026-06-01 10:00:00', 'SUCCEEDED')")
                            .param(v2.digest()).update();
                }
            });
            assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> migrator.run(watchedConn, TARGET, List.of(SCRIPT, v2),
                    _ -> List.of(), (_, _, _) -> { }, (_, _, _, _) -> false, (_, _, _, _) -> Optional.of(false))).code());
        }
    }

    @Test
    void rollsBackOnMissingOracleSchemaCreateFailuresAndRuntimeExceptions() throws SQLException {
        // 1. Oracle missing schema rolls back before throwing MigrationException.
        Connection oracleConn = mock(Connection.class);
        DatabaseMetaData oracleMeta = mock(DatabaseMetaData.class);
        Statement oracleStmt = mock(Statement.class);
        ResultSet emptyRs = mock(ResultSet.class);
        when(oracleConn.getMetaData()).thenReturn(oracleMeta);
        when(oracleMeta.getDatabaseProductName()).thenReturn("Oracle");
        when(oracleMeta.supportsSchemasInTableDefinitions()).thenReturn(true);
        when(oracleMeta.storesUpperCaseIdentifiers()).thenReturn(true);
        when(oracleConn.createStatement()).thenReturn(oracleStmt);
        when(oracleStmt.executeQuery(anyString())).thenReturn(emptyRs);
        when(emptyRs.next()).thenReturn(false);

        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class,
                () -> migrator.run(oracleConn, TARGET, List.of(SCRIPT))).code());
        verify(oracleConn).rollback();

        // 2. create() suppresses rollback and exists-check SQLExceptions onto original SQLException.
        Connection createConn = mock(Connection.class);
        DatabaseMetaData createMeta = mock(DatabaseMetaData.class);
        Statement createStmt = mock(Statement.class);
        ResultSet noSchemas = mock(ResultSet.class);
        when(createConn.getMetaData()).thenReturn(createMeta);
        when(createMeta.getDatabaseProductName()).thenReturn("H2");
        when(createMeta.supportsSchemasInTableDefinitions()).thenReturn(true);
        when(createMeta.storesUpperCaseIdentifiers()).thenReturn(true);
        when(createMeta.getSearchStringEscape()).thenReturn("\\");
        when(createMeta.getSchemas(any(), any())).thenReturn(noSchemas).thenThrow(new SQLException("exists check failed"));
        when(noSchemas.next()).thenReturn(false);
        when(createConn.createStatement()).thenReturn(createStmt);
        SQLException ddlFailure = new SQLException("create schema failed");
        SQLException rollbackFailure = new SQLException("rollback failed");
        when(createStmt.execute(anyString())).thenThrow(ddlFailure);
        doThrow(rollbackFailure).when(createConn).rollback();

        SQLException thrown = assertThrows(SQLException.class, () -> migrator.run(createConn, TARGET, List.of(SCRIPT)));
        assertSame(ddlFailure, thrown);
        assertEquals(2, thrown.getSuppressed().length);
        assertSame(rollbackFailure, thrown.getSuppressed()[0]);

        // 3. RuntimeException from ScriptExecutor triggers rollback.
        AtomicInteger rollbacks = new AtomicInteger();
        try (Connection real = database.getConnection()) {
            Connection counted = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                if ("rollback".equals(method.getName())) {
                    rollbacks.incrementAndGet();
                }
                return invoke(real, method, args);
            });
            assertThrows(IllegalStateException.class, () -> migrator.run(counted, TARGET, List.of(SCRIPT),
                    _ -> List.of(), (_, _, _) -> { }, (_, _, _, _) -> {
                        throw new IllegalStateException("boom");
                    }));
        }
        assertTrue(rollbacks.get() >= 1);
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0005")
    void lazyMetadataReadsAvoidUnnecessaryCatalogCallsOnPostgres() throws SQLException {
        AtomicInteger getColumnsCalls = new AtomicInteger();
        AtomicInteger getPrimaryKeysCalls = new AtomicInteger();
        AtomicInteger getIndexInfoCalls = new AtomicInteger();
        MigrationScript alterScript = script("""
                CREATE TABLE app.lazy (id INTEGER PRIMARY KEY, note VARCHAR(20), gone INTEGER);
                INSERT INTO app.lazy (id, note, gone) VALUES (1, 'v', 2);
                ALTER TABLE app.lazy ALTER COLUMN note SET NOT NULL;
                ALTER TABLE app.lazy DROP COLUMN gone;
                """);
        try (Connection real = database.getConnection()) {
            Connection postgresView = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                if ("getMetaData".equals(method.getName())) {
                    DatabaseMetaData realMeta = real.getMetaData();
                    return Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class}, (_, asked, params) -> {
                        switch (asked.getName()) {
                            case "getDatabaseProductName" -> {
                                return "PostgreSQL";
                            }
                            case "getColumns" -> getColumnsCalls.incrementAndGet();
                            case "getPrimaryKeys" -> getPrimaryKeysCalls.incrementAndGet();
                            case "getIndexInfo" -> getIndexInfoCalls.incrementAndGet();
                            default -> {
                            }
                        }
                        return invoke(realMeta, asked, params);
                    });
                }
                return invoke(real, method, args);
            });
            assertEquals(1, migrator.run(postgresView, TARGET, List.of(alterScript)));
        }
        assertEquals(0, getColumnsCalls.get());
        assertEquals(0, getPrimaryKeysCalls.get());
        assertEquals(0, getIndexInfoCalls.get());

        // On a product that needs column metadata for SET NOT NULL (e.g. MariaDB) but does not rebuild,
        // DROP COLUMN makes 0 metadata calls and SET NOT NULL makes 1 getColumns call and 0 PK/index calls.
        AtomicInteger mariaColumnsCalls = new AtomicInteger();
        AtomicInteger mariaPkCalls = new AtomicInteger();
        AtomicInteger mariaIdxCalls = new AtomicInteger();
        MigrationScript mariaScript = script("""
                CREATE TABLE app.lazy_m (id INTEGER PRIMARY KEY, note VARCHAR(20), gone INTEGER);
                INSERT INTO app.lazy_m (id, note, gone) VALUES (1, 'v', 2);
                ALTER TABLE app.lazy_m DROP COLUMN gone;
                """);
        JdbcDataSource mariaDs = new JdbcDataSource();
        mariaDs.setURL("jdbc:h2:mem:lazy_maria_" + UUID.randomUUID() + ";MODE=MariaDB");
        try (Connection real = mariaDs.getConnection()) {
            try (Statement init = real.createStatement()) {
                init.execute("CREATE SCHEMA IF NOT EXISTS app");
            }
            Connection mariaView = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                if ("createStatement".equals(method.getName()) && (args == null || args.length == 0)) {
                    Statement realStmt = real.createStatement();
                    return Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[] {Statement.class}, (_, stmtMethod, stmtArgs) -> {
                        if ("executeQuery".equals(stmtMethod.getName())
                                && stmtArgs != null && stmtArgs.length == 1
                                && DatabaseProduct.MARIADB.ddl().sessionBackslashEscapesQuery().orElseThrow().equals(stmtArgs[0])) {
                            ResultSet modeRows = mock(ResultSet.class);
                            when(modeRows.next()).thenReturn(true, false);
                            when(modeRows.getInt(1)).thenReturn(1);
                            return modeRows;
                        }
                        return invoke(realStmt, stmtMethod, stmtArgs);
                    });
                }
                if ("getMetaData".equals(method.getName())) {
                    DatabaseMetaData realMeta = real.getMetaData();
                    return Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class}, (_, asked, params) -> {
                        switch (asked.getName()) {
                            case "getDatabaseProductName" -> {
                                return "MariaDB";
                            }
                            case "getColumns" -> mariaColumnsCalls.incrementAndGet();
                            case "getPrimaryKeys" -> mariaPkCalls.incrementAndGet();
                            case "getIndexInfo" -> mariaIdxCalls.incrementAndGet();
                            default -> {
                            }
                        }
                        return invoke(realMeta, asked, params);
                    });
                }
                return invoke(real, method, args);
            });
            MigrationTarget mariaTarget = new MigrationTarget("app", "history_m", "db/maria");
            assertEquals(1, migrator.run(mariaView, mariaTarget, List.of(mariaScript)));
        }
        assertEquals(0, mariaColumnsCalls.get());
        assertEquals(0, mariaPkCalls.get());
        assertEquals(0, mariaIdxCalls.get());
    }

    @Test
    void supportsUnqualifiedTableNameInSetNotNullAndDropColumn() throws SQLException {
        MigrationScript unqualified = script("""
                CREATE TABLE plain_unqualified (id INTEGER PRIMARY KEY, note VARCHAR(20), gone INTEGER);
                INSERT INTO plain_unqualified (id, note, gone) VALUES (1, 'ok', 2);
                ALTER TABLE plain_unqualified ALTER COLUMN note SET NOT NULL;
                ALTER TABLE plain_unqualified DROP COLUMN gone;
                """);
        assertEquals(1, run(List.of(unqualified), _ -> { }));
        assertEquals(List.of("1 ok"), texts("SELECT id || ' ' || note FROM plain_unqualified"));
    }

    @Test
    void ambiguousCreateIndexQualificationFailsWithoutEchoingRawSql() {
        MigrationScript ambiguous = script("CREATE TABLE app.t (id INTEGER); CREATE INDEX s1.ix ON t (id);");
        MigrationException failure = assertThrows(MigrationException.class, () -> run(List.of(ambiguous), _ -> { }));
        assertEquals(MigrationCode.FAILED, failure.code());
        String message = failure.getMessage();
        assertTrue(message.contains(ambiguous.file()), message);
        assertFalse(message.contains("s1.ix"), message);
        assertFalse(message.contains("CREATE INDEX"), message);
        assertEquals(List.of(), attempts());
        assertEquals(List.of(), madeTables());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0007")
    void customSqlTargetAndOverridesPropagateToTranslatorAndAlterMetadata() throws SQLException {
        // Custom 8th SqlTarget bypasses DatabaseProduct.ofProductName entirely and applies shared overrides.
        DdlSyntax recordingDdl = new DdlSyntax() {
            @Override
            public boolean ddlCommitsImmediately() {
                return DatabaseProduct.H2.ddl().ddlCommitsImmediately();
            }

            @Override
            public boolean needsColumnMetadataForSetNotNull() {
                return true;
            }

            @Override
            public List<String> setNotNull(String table, String column, List<Column> currentColumns, List<String> currentIndexes) {
                Column found = DdlSyntax.columnNamed(table, column, currentColumns);
                assertEquals("CHARACTER VARYING(64)", found.type());
                return DatabaseProduct.H2.ddl().setNotNull(table, column, currentColumns, currentIndexes);
            }

            @Override
            public String checksQuery(String schema) {
                return DatabaseProduct.H2.ddl().checksQuery(schema);
            }

            @Override
            public Optional<String> identityRestart(String table, String column, long next) {
                return Optional.empty();
            }

            @Override
            public List<String> addColumns(String table, List<Column> columns) {
                return DatabaseProduct.H2.ddl().addColumns(table, columns);
            }
        };
        SqlTarget customTarget = new SqlTarget() {
            @Override
            public SqlDialect dialect() {
                return DatabaseProduct.H2.dialect();
            }

            @Override
            public ColumnTypes columnTypes() {
                return DatabaseProduct.H2.columnTypes();
            }

            @Override
            public DdlSyntax ddl() {
                return recordingDdl;
            }
        };
        ColumnTypeOverrides overrides = new ColumnTypeOverrides(Map.of("varchar", "CHARACTER VARYING(64)"), Map.of());
        HistoryMigrator customMigrator = new HistoryMigrator(Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC), "Custom", overrides);
        MigrationScript customScript = MigrationScript.of(1, "V1__custom.sql",
                "CREATE TABLE app.custom_override (id ${bigint} PRIMARY KEY, note ${varchar(12)});\n"
                        + "ALTER TABLE app.custom_override ALTER COLUMN note SET NOT NULL;");
        AtomicBoolean sawConfiguredTarget = new AtomicBoolean();
        try (Connection real = database.getConnection()) {
            Connection unknownProduct = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                if ("getMetaData".equals(method.getName())) {
                    DatabaseMetaData realMeta = real.getMetaData();
                    return Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class}, (_, asked, params) ->
                            "getDatabaseProductName".equals(asked.getName()) ? "CustomEngine" : invoke(realMeta, asked, params));
                }
                return invoke(real, method, args);
            });
            assertEquals(1, customMigrator.run(unknownProduct, customTarget, new MigrationTarget("app", "custom_history", "db/custom"),
                    List.of(customScript), _ -> List.of(), (effectiveTarget, _, _) ->
                            sawConfiguredTarget.set("CHARACTER VARYING(64)".equals(effectiveTarget.columnTypes().varcharType(12)))));
        }
        assertTrue(sawConfiguredTarget.get());
        assertEquals(List.of(64), onOther.sql(
                "SELECT character_maximum_length FROM information_schema.columns WHERE LOWER(table_name) = 'custom_override' AND LOWER(column_name) = 'note'")
                .query(Integer.class).list());
    }
}
