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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.base.Timestamps;

/** What the caller of {@link HistoryMigrator} relies on beyond applying scripts, on H2. */
class HistoryContractTest {
    private static final MigrationTarget TARGET = new MigrationTarget("app", "history", "db/main");
    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00.123456Z");

    private EmbeddedDatabase database;
    private Connection connection;
    private SingleConnectionDataSource dataSource;
    private JdbcClient jdbc;

    @BeforeEach
    void openDatabase() throws SQLException {
        database = new EmbeddedDatabaseBuilder().setName(UUID.randomUUID().toString()).setType(EmbeddedDatabaseType.H2).build();
        connection = database.getConnection();
        dataSource = new SingleConnectionDataSource(connection, true);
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

    // TODO-CASE a check of a database reads only: it makes no schema and no table
    @Test
    void aCheckWritesNothing() {
        List<MigrationScript> scripts = List.of(MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);"));
        assertEquals(MigrationCode.PENDING, assertThrows(MigrationException.class, () -> migrator().verify(TARGET, scripts)).code());
        assertTrue(migrator().readHistory(TARGET).isEmpty());
        assertEquals(0, count("SELECT COUNT(*) FROM information_schema.schemata WHERE LOWER(schema_name) = 'app'"));

        migrator().migrate(TARGET, scripts);
        assertEquals(List.of(Outcome.SUCCEEDED), migrator().verify(TARGET, scripts).rows().stream().map(HistoryRow::outcome).toList());
    }

    // TODO-CASE the row of the attempt is there with the time of the attempt in microseconds while the file runs
    @Test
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

    // TODO-CASE what a body wrote before a failing statement is rolled back with the attempt, which is recorded as failed
    @Test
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

    // TODO-CASE a database failure of the body's own is a failed attempt, not a refusal
    @Test
    void aDatabaseFailureOfTheBodyIsAFailedAttempt() {
        List<MigrationScript> scripts = List.of(MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);"));
        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> migrator().migrate(TARGET, scripts, (_, _) -> {
            throw new DataIntegrityViolationException("the data does not allow it");
        })).code());
        assertEquals(1, count("SELECT COUNT(*) FROM app.history WHERE outcome = 'FAILED'"));
    }

    // TODO-CASE a run inside a transaction of the caller is refused before anything is done
    @Test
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

    // TODO-CASE a script as written runs its statements as the file has them, and a placeholder nobody fills is refused
    @Test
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

    // TODO-CASE the caller's placeholders are filled outside quoted text only, translated or as written
    @ParameterizedTest
    @EnumSource(ScriptSpelling.class)
    void theCallersPlaceholdersAreFilledOutsideQuotedText(ScriptSpelling spelling) {
        MigrationOptions options = Migrators.OPTIONS.withSpelling(spelling).withPlaceholders(Map.of("long_text", "VARCHAR(4000)"));
        migrator(options).migrate(TARGET, List.of(MigrationScript.of(1, "V1__a.sql",
                "CREATE TABLE app.p (v ${long_text}, s VARCHAR(20)); -- ${long_text}\nINSERT INTO app.p (v, s) VALUES ('x', '${long_text}');")));
        assertEquals("${long_text}", jdbc.sql("SELECT s FROM app.p").query(String.class).single());
        assertEquals(4000, count("SELECT character_maximum_length FROM information_schema.columns WHERE LOWER(table_name) = 'p' AND LOWER(column_name) = 'v'"));
    }

    // TODO-CASE a placeholder name the translator knows is not the caller's to fill
    @Test
    void aBuiltInPlaceholderCannotBeTaken() {
        assertThrows(IllegalArgumentException.class, () -> Migrators.OPTIONS.withPlaceholders(Map.of("clob", "TEXT")));
        assertThrows(IllegalArgumentException.class, () -> Migrators.OPTIONS.withPlaceholders(Map.of("a b", "TEXT")));
        assertThrows(IllegalArgumentException.class, () -> MigrationOptions.of("Example", new Timestamps(ChronoUnit.NANOS)));
    }

    // TODO-CASE an applied script with an accepted earlier text passes a run and a check
    @Test
    void anAcceptedEarlierTextIsNotAChange() {
        MigrationScript first = MigrationScript.of(1, "V1__a.sql", "CREATE TABLE app.a (id INTEGER);");
        MigrationScript edited = MigrationScript.of(1, "V1__a.sql", "-- reworded\nCREATE TABLE app.a (id INTEGER);");
        migrator().migrate(TARGET, List.of(first));
        assertEquals(MigrationCode.CHANGED, assertThrows(MigrationException.class, () -> migrator().verify(TARGET, List.of(edited))).code());

        HistoryMigrator accepting = migrator(Migrators.OPTIONS.withAcceptedDigests(List.of(new AcceptedDigest(1, "V1__a.sql", first.digest(), true))));
        assertEquals(List.of(), accepting.migrate(TARGET, List.of(edited)));
        accepting.verify(TARGET, List.of(edited));
    }

    // TODO-CASE a stopped script goes on under an accepted earlier text only when that text has the same statements
    @Test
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

    // TODO-CASE the time column the runner makes keeps at least the precision asked for
    @Test
    void theTimeColumnKeepsThePrecisionAskedFor() {
        Timestamps micros = new Timestamps(ChronoUnit.MICROS);
        assertEquals("DATETIME(6)", HistoryTable.widened("DATETIME(3)", micros));
        assertEquals("DATETIME2(6)", HistoryTable.widened("DATETIME2(3)", micros));
        assertEquals("DATETIME(3)", HistoryTable.widened("DATETIME(3)", new Timestamps(ChronoUnit.SECONDS)));
        assertEquals("TIMESTAMP", HistoryTable.widened("TIMESTAMP", micros));
        assertFalse(HistoryTable.widened("TIMESTAMP(9)", micros).contains("(6)"));
    }
}
