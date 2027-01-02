// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;

/** The runs {@link HistoryMigrator} refuses because the scripts and the history do not fit, on H2: nothing is applied and no attempt is added. */
@VeridgerKind("MIG")
class HistoryRefusalTest {
    private static final MigrationTarget TARGET = new MigrationTarget("app", "history", "db/main");
    private static final MigrationScript FIRST = script(1, "CREATE TABLE app.one (id INTEGER)");
    private static final MigrationScript SECOND = script(2, "CREATE TABLE app.two (id INTEGER)");

    private EmbeddedDatabase database;
    private Connection other;
    private JdbcClient jdbc;

    @BeforeEach
    void openDatabase() throws SQLException {
        database = new EmbeddedDatabaseBuilder().setName(UUID.randomUUID().toString()).setType(EmbeddedDatabaseType.H2).build();
        other = database.getConnection();
        jdbc = JdbcClient.create(new SingleConnectionDataSource(other, true));
    }

    @AfterEach
    void closeDatabase() throws SQLException {
        other.close();
        database.shutdown();
    }

    private static MigrationScript script(long version, String sql) {
        byte[] bytes = sql.getBytes(StandardCharsets.UTF_8);
        return new MigrationScript(version, "V" + version + "__change.sql", bytes, Digests.sha256Hex(bytes), "");
    }

    private int run(List<MigrationScript> scripts) throws SQLException {
        try (Connection connection = database.getConnection()) {
            return Migrators.on(connection).migrate(TARGET, scripts).size();
        }
    }

    private MigrationCode refusal(List<MigrationScript> scripts) {
        return assertThrows(MigrationException.class, () -> run(scripts)).code();
    }

    private long attempts() {
        return jdbc.sql("SELECT COUNT(*) FROM app.history").query(Long.class).single();
    }

    private long madeTables() {
        return jdbc.sql("SELECT COUNT(*) FROM information_schema.tables WHERE LOWER(table_schema) = 'app' AND LOWER(table_name) IN ('one', 'two')")
                .query(Long.class).single();
    }

    @Test
    void numbersThatDoNotFollowOneAnotherAreRefusedBeforeAnythingRuns() {
        assertEquals(MigrationCode.GAP, refusal(List.of(SECOND)));
        assertEquals(0, attempts());
        assertEquals(0, madeTables());
    }

    @Test
    void anAppliedScriptThatIsGoneOrChangedIsRefused() throws SQLException {
        assertEquals(1, run(List.of(FIRST)));

        assertEquals(MigrationCode.MISSING, refusal(List.of()));
        assertEquals(MigrationCode.CHANGED, refusal(List.of(script(1, "CREATE TABLE app.one (id BIGINT)"), SECOND)));
        assertEquals(1, attempts(), "no attempt is added");
        assertEquals(1, madeTables(), "the pending script did not run");
    }

    @Test
    void aScriptThatIsNotAppliedBelowAnAppliedOneIsRefused() throws SQLException {
        assertEquals(2, run(List.of(FIRST, SECOND)));
        jdbc.sql("DELETE FROM app.history WHERE version = 1").update();

        assertEquals(MigrationCode.OUT_OF_ORDER, refusal(List.of(FIRST, SECOND)));
        assertEquals(1, attempts());
    }

    @Test
    void anOutcomeThatIsNotKnownStopsTheRun() throws SQLException {
        assertEquals(1, run(List.of(FIRST)));
        jdbc.sql("UPDATE app.history SET outcome = 'DONE' WHERE version = 1").update();

        assertEquals(MigrationCode.FAILED, refusal(List.of(FIRST, SECOND)));
        assertEquals(1, madeTables());
    }

    @Test
    void aGuardThatRefusesLeavesNoAttempt() throws SQLException {
        IllegalStateException refused = new IllegalStateException("not now");
        try (Connection connection = database.getConnection()) {
            assertEquals(refused, assertThrows(IllegalStateException.class,
                    () -> Migrators.on(connection).migrate(TARGET, List.of(FIRST), (_, _) -> {
                        throw refused;
                    })));
        }
        assertEquals(0, attempts());
        assertEquals(0, madeTables());
    }

    /** The connection of {@code real}, whose commit does {@code commit} once {@code lost} is set. */
    private static Connection losing(Connection real, AtomicBoolean lost, boolean commitsFirst) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
            try {
                if (lost.get() && method.getName().equals("commit")) {
                    if (commitsFirst) {
                        real.commit();
                    }
                    lost.set(false);
                    throw new SQLException("the answer was lost", "08006");
                }
                return method.invoke(real, args);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        });
    }

    /** A commit whose answer is lost may have happened: when the history does not show it, it is said to be unknown, and no failed attempt is written over it. */
    @Test
    void aFailedFinalCommitIsAnUnknownOutcomeAndAddsNoRow() throws SQLException {
        AtomicBoolean lost = new AtomicBoolean();
        try (Connection real = database.getConnection()) {
            // As a pool gives it: the cleanup after the commit does not turn auto-commit on, which would commit what is left.
            real.setAutoCommit(false);
            MigrationException unknown = assertThrows(MigrationException.class,
                    () -> Migrators.on(losing(real, lost, false)).migrate(TARGET, List.of(FIRST), (_, _) -> lost.set(true)));
            assertEquals(MigrationCode.COMMIT_OUTCOME_UNKNOWN, unknown.code());
        }
        assertEquals(0, attempts());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0020")
    void aCommitWhoseAnswerIsLostCountsWhenTheHistoryShowsIt() throws SQLException {
        AtomicBoolean lost = new AtomicBoolean();
        try (Connection real = database.getConnection()) {
            real.setAutoCommit(false);
            assertEquals(List.of(FIRST), Migrators.on(losing(real, lost, true)).migrate(TARGET, List.of(FIRST), (_, script) -> {
                script.run();
                lost.set(true);
            }));
            real.commit();
        }
        assertEquals(1, attempts());
        assertEquals("SUCCEEDED", jdbc.sql("SELECT outcome FROM app.history").query(String.class).single());
    }
}
