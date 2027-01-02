// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.event.Level;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.LogCapture;

/** What the caller of {@link HistoryMigrator} relies on beyond applying scripts, on H2. */
@VeridgerKind("MIG")
class HistoryContractTest {
    private static final MigrationTarget TARGET = new MigrationTarget("app", "history", "db/main");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00.123456Z");

    private EmbeddedDatabase database;
    private Connection connection;
    private DataSource dataSource;
    private JdbcClient jdbc;

    @BeforeEach
    void openDatabase() throws SQLException {
        database = new EmbeddedDatabaseBuilder().setName(UUID.randomUUID().toString()).setType(EmbeddedDatabaseType.H2).build();
        connection = database.getConnection();
        dataSource = Migrators.sharing(connection);
        jdbc = JdbcClient.create(dataSource);
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        connection.close();
        database.shutdown();
    }

    private HistoryMigrator migrator(MigrationOptions options) {
        return Migrators.over(dataSource, options);
    }

    private HistoryMigrator migrator() {
        return migrator(Migrators.OPTIONS);
    }

    private long count(String query) {
        return jdbc.sql(query).query(Long.class).single();
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0008")
    void aCheckWritesNothing() {
        List<MigrationScript> scripts = List.of(MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);"));
        assertEquals(MigrationCode.PENDING, assertThrows(MigrationException.class, () -> migrator().verify(TARGET, scripts)).code());
        assertTrue(migrator().readHistory(TARGET).isEmpty());
        assertEquals(0, count("SELECT COUNT(*) FROM information_schema.schemata WHERE LOWER(schema_name) = 'app'"));

        migrator().migrate(TARGET, scripts);
        assertEquals(List.of(Outcome.SUCCEEDED), migrator().verify(TARGET, scripts).rows().stream().map(HistoryRow::outcome).toList());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0009")
    void theRowOfTheAttemptIsThereWhileTheFileRuns() {
        MigrationScript script = MigrationScript.of(1, "V1__a.sql",
                "CREATE TABLE app.seen (at TIMESTAMP(6));\nINSERT INTO app.seen SELECT MAX(h.applied_at) FROM app.history h WHERE h.version = 1;");
        List<Instant> told = new ArrayList<>();
        migrator().migrate(TARGET, List.of(script), (attempt, statements) -> {
            told.add(attempt.appliedAt());
            statements.run();
        });
        assertEquals(List.of(NOW), told);
        assertEquals(NOW, migrator().readHistory(TARGET).orElseThrow().rows().getFirst().appliedAt());
        assertEquals(1, count("SELECT COUNT(*) FROM app.seen WHERE at = TIMESTAMP '2026-06-01 10:00:00.123456'"));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0010")
    void theWritesOfABodyAreRolledBackWithTheFailure() {
        jdbc.sql("CREATE TABLE audit (id INTEGER)").update();
        List<MigrationScript> scripts = List.of(MigrationScript.of(1, "V1__a.sql", "INSERT INTO app.no_such_table (id) VALUES (1);"));
        MigrationException failed = assertThrows(MigrationException.class, () -> migrator().migrate(TARGET, scripts, (_, statements) -> {
            jdbc.sql("INSERT INTO audit (id) VALUES (1)").update();
            statements.run();
        }));
        assertEquals(MigrationCode.FAILED, failed.code());
        assertEquals(0, count("SELECT COUNT(*) FROM audit"));
        assertEquals(1, count("SELECT COUNT(*) FROM app.history WHERE outcome = 'FAILED'"));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0011")
    void aDatabaseFailureOfTheBodyIsAFailedAttempt() {
        List<MigrationScript> scripts = List.of(MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);"));
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> migrator().migrate(TARGET, scripts, (_, _) -> {
            throw new DataIntegrityViolationException("the data does not allow it");
        })).code());
        assertEquals(1, count("SELECT COUNT(*) FROM app.history WHERE outcome = 'FAILED'"));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0012")
    void aRunInsideATransactionIsRefused() {
        TransactionTemplate outer = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        outer.executeWithoutResult(_ -> {
            assertThrows(IllegalStateException.class, () -> migrator().prepare(TARGET));
            assertThrows(IllegalStateException.class, () -> migrator().migrate(TARGET, List.of()));
        });
    }

    private static Connection recording(Connection real, List<String> statements) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
            try {
                Object result = method.invoke(real, args);
                if (!method.getName().equals("createStatement") && !method.getName().equals("prepareStatement")) {
                    return result;
                }
                if (args != null && args[0] instanceof String sql) {
                    statements.add(sql);
                    return result;
                }
                Class<?> type = result instanceof PreparedStatement ? PreparedStatement.class : Statement.class;
                return Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[] {type}, (_, called, parameters) -> {
                    if (parameters != null && parameters[0] instanceof String sql) {
                        statements.add(sql);
                    }
                    try {
                        return called.invoke(result, parameters);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        });
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0013")
    void aScriptAsWrittenIsNotRewritten() {
        List<String> statements = new ArrayList<>();
        HistoryMigrator asWritten = Migrators.on(recording(connection, statements), Migrators.OPTIONS.withSpelling(ScriptSpelling.AS_WRITTEN));
        asWritten.migrate(TARGET, List.of(MigrationScript.of(1, "V1__a.sql",
                "CREATE TABLE app.w (id INTEGER, note VARCHAR(20));\nALTER TABLE app.w ALTER COLUMN note SET NOT NULL;")));
        assertTrue(statements.contains("CREATE TABLE app.w (id INTEGER, note VARCHAR(20))"), statements.toString());
        assertTrue(statements.contains("ALTER TABLE app.w ALTER COLUMN note SET NOT NULL"), statements.toString());

        List<MigrationScript> scripts = List.of(
                MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.w (id INTEGER, note VARCHAR(20));\nALTER TABLE app.w ALTER COLUMN note SET NOT NULL;"),
                MigrationScript.of(2, "V2__b.sql", "CREATE TABLE app.x (id ${bigint});"));
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> asWritten.migrate(TARGET, scripts)).code());
        assertEquals(1, count("SELECT COUNT(*) FROM app.history"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-MIG-0014")
    @EnumSource(ScriptSpelling.class)
    void theCallersPlaceholdersAreFilledOutsideQuotedText(ScriptSpelling spelling) {
        MigrationOptions options = Migrators.OPTIONS.withSpelling(spelling).withPlaceholders(Map.of("long_text", "VARCHAR(4000)"));
        migrator(options).migrate(TARGET, List.of(MigrationScript.of(1, "V1__a.sql",
                "CREATE TABLE app.p (v ${long_text}, s VARCHAR(20)); -- ${long_text}\nINSERT INTO app.p (v, s) VALUES ('x', '${long_text}');")));
        assertEquals("${long_text}", jdbc.sql("SELECT s FROM app.p").query(String.class).single());
        assertEquals(4000, count("SELECT character_maximum_length FROM information_schema.columns WHERE LOWER(table_name) = 'p' AND LOWER(column_name) = 'v'"));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0015")
    void aBuiltInPlaceholderCannotBeTaken() {
        assertThrows(IllegalArgumentException.class, () -> Migrators.OPTIONS.withPlaceholders(Map.of("clob", "TEXT")));
        assertThrows(IllegalArgumentException.class, () -> Migrators.OPTIONS.withPlaceholders(Map.of("a b", "TEXT")));
        assertThrows(IllegalArgumentException.class, () -> MigrationOptions.of("Example", new Timestamps(ChronoUnit.NANOS)));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0016")
    void anAcceptedEarlierTextIsNotAChange() {
        MigrationScript first = MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);");
        MigrationScript edited = MigrationScript.of(1, "V1__a.sql", "-- reworded\nCREATE TABLE app.a (id INTEGER);");
        migrator().migrate(TARGET, List.of(first));
        assertEquals(MigrationCode.CHANGED, assertThrows(MigrationException.class, () -> migrator().verify(TARGET, List.of(edited))).code());

        HistoryMigrator accepting = migrator(Migrators.OPTIONS.withAcceptedDigests(List.of(new AcceptedDigest(1, "V1__a.sql", first.digest(), true))));
        assertEquals(List.of(), accepting.migrate(TARGET, List.of(edited)));
        accepting.verify(TARGET, List.of(edited));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0017")
    void aStoppedScriptGoesOnOnlyWhenTheEarlierTextHasTheSameStatements() {
        String statements = "CREATE TABLE app.a (id INTEGER); INSERT INTO app.a (id) VALUES (1); CREATE TABLE app.b (id app.late);";
        MigrationScript first = MigrationScript.of(1, "V1__a.sql", statements);
        MigrationScript reworded = MigrationScript.of(1, "V1__a.sql", "-- reworded\n" + statements);
        assertThrows(MigrationException.class, () -> migrator().migrate(TARGET, List.of(first)));

        HistoryMigrator other = migrator(Migrators.OPTIONS.withAcceptedDigests(List.of(new AcceptedDigest(1, "V1__a.sql", first.digest(), false))));
        assertEquals(MigrationCode.PARTIAL_CHANGED, assertThrows(MigrationException.class, () -> other.migrate(TARGET, List.of(reworded))).code());

        jdbc.sql("CREATE DOMAIN app.late AS INTEGER").update();
        HistoryMigrator same = migrator(Migrators.OPTIONS.withAcceptedDigests(List.of(new AcceptedDigest(1, "V1__a.sql", first.digest(), true))));
        assertEquals(List.of(reworded), same.migrate(TARGET, List.of(reworded)));
        assertEquals(1, count("SELECT COUNT(*) FROM app.a"));
    }

    // TODO-CASE a new history table, its progress table and its lock table name their primary keys after themselves
    @Test
    void thePrimaryKeysOfNewHistoryTablesAreNamed() {
        migrator().prepare(TARGET);
        assertEquals(List.of("pk_history", "pk_history_lock", "pk_history_progress"), jdbc.sql("SELECT LOWER(constraint_name) FROM information_schema.table_constraints "
                + "WHERE constraint_type = 'PRIMARY KEY' AND LOWER(table_schema) = 'app' ORDER BY 1").query(String.class).list());
    }

    // TODO-CASE every applied script is logged once at info level and a run that applies nothing logs none
    @Test
    void anAppliedScriptIsLoggedOnce() {
        List<MigrationScript> scripts = List.of(MigrationScript.of(1, "V1__logged_once.sql", "CREATE TABLE app.logged (id INTEGER);"));
        try (LogCapture log = LogCapture.of(Level.INFO, HistoryMigrator.class)) {
            migrator().migrate(TARGET, scripts);
            migrator().migrate(TARGET, scripts);
            assertEquals(List.of("applied V1 V1__logged_once.sql (attempt 1)"),
                    log.messages().stream().filter(message -> message.contains("V1__logged_once.sql")).toList());
        }
    }

    // TODO-CASE the text a body is given is the one with the placeholders filled and translated
    @Test
    void theTextOfTheStatementsIsTheOneTheDatabaseIsGiven() {
        List<String> seen = new ArrayList<>();
        migrator(Migrators.OPTIONS.withPlaceholders(Map.of("long_text", "VARCHAR(4000)"))).migrate(TARGET,
                List.of(MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.q (v ${long_text}, b ${clob});\r\n")), (_, statements) -> {
                    seen.add(statements.sql());
                    statements.run();
                });
        assertEquals(List.of("CREATE TABLE app.q (v VARCHAR(4000), b " + DatabaseProduct.H2.columnTypes().clobType() + ");\n"), seen);
    }

    // TODO-CASE a failure of one script carries its number and file whether it is the translation, the transaction or the claim
    @Test
    void aFailureOfAScriptNamesIt() {
        MigrationScript untranslatable = MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id ${nothing});");
        assertNames(untranslatable, assertThrows(MigrationException.class, () -> migrator().migrate(TARGET, List.of(untranslatable))));

        MigrationScript script = MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);");
        HistoryMigrator unable = Migrators.over(noAttemptTransactions(dataSource), Migrators.OPTIONS);
        assertNames(script, assertThrows(MigrationException.class, () -> unable.migrate(TARGET, List.of(script))));

        jdbc.sql("ALTER TABLE app.history ADD CONSTRAINT nothing_is_claimed CHECK (version < 0)").update();
        assertNames(script, assertThrows(MigrationException.class, () -> migrator().migrate(TARGET, List.of(script))));
    }

    /** Begins every transaction but that of an attempt: the connection refuses the manager there, whether it is a fresh one or the one the run keeps. */
    private static DataSource noAttemptTransactions(DataSource dataSource) {
        return new DelegatingDataSource(dataSource) {
            @Override
            public Connection getConnection() throws SQLException {
                Connection connection = super.getConnection();
                return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                    if ("getAutoCommit".equals(method.getName()) && StackWalker.getInstance().walk(frames -> frames.anyMatch(frame -> "attempt".equals(frame.getMethodName())
                            && frame.getClassName().startsWith(HistoryMigrator.class.getName())))) {
                        throw new SQLException("no transaction");
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
            }
        };
    }

    private static void assertNames(MigrationScript script, MigrationException failed) {
        assertEquals(MigrationCode.FAILED, failed.code(), failed.getMessage());
        assertEquals(script.version(), failed.version().orElseThrow(), failed.getMessage());
        assertEquals(script.file(), failed.file().orElseThrow(), failed.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0018")
    void theTimeColumnKeepsThePrecisionAskedFor() {
        Timestamps micros = new Timestamps(ChronoUnit.MICROS);
        assertEquals("DATETIME(6)", HistoryTable.widened("DATETIME(3)", micros));
        assertEquals("DATETIME2(6)", HistoryTable.widened("DATETIME2(3)", micros));
        assertEquals("DATETIME(3)", HistoryTable.widened("DATETIME(3)", new Timestamps(ChronoUnit.SECONDS)));
        assertEquals("TIMESTAMP", HistoryTable.widened("TIMESTAMP", micros));
        assertFalse(HistoryTable.widened("TIMESTAMP(9)", micros).contains("(6)"));
    }
}
