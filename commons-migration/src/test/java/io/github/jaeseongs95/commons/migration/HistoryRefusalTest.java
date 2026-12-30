// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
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

import io.github.jaeseongs95.commons.base.Digests;

/** The runs {@link HistoryMigrator} refuses because the scripts and the history do not fit, on H2: nothing is applied and no attempt is added. */
class HistoryRefusalTest {
    private static final MigrationTarget TARGET = new MigrationTarget("app", "history", "db/main");
    private static final MigrationScript FIRST = script(1, "CREATE TABLE app.one (id INTEGER)");
    private static final MigrationScript SECOND = script(2, "CREATE TABLE app.two (id INTEGER)");

    private final HistoryMigrator migrator = new HistoryMigrator(Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC), "Example", Set.of());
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
            return migrator.run(connection, TARGET, scripts);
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
                    () -> migrator.run(connection, TARGET, List.of(FIRST), _ -> List.of(), (_, _, _) -> {
                        throw refused;
                    })));
        }
        assertEquals(0, attempts());
        assertEquals(0, madeTables());
    }

    /** A commit whose answer is lost may have happened: it is said to be unknown, and no failed attempt is written over it. */
    @Test
    void aFailedFinalCommitIsAnUnknownOutcomeAndAddsNoRow() throws SQLException {
        AtomicBoolean lost = new AtomicBoolean();
        try (Connection real = database.getConnection()) {
            Connection failing = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                if (lost.get() && method.getName().equals("commit")) {
                    throw new SQLException("the answer was lost", "08006");
                }
                try {
                    return method.invoke(real, args);
                } catch (InvocationTargetException failure) {
                    throw failure.getCause();
                }
            });
            SQLException unknown = assertThrows(SQLException.class,
                    () -> migrator.run(failing, TARGET, List.of(FIRST), _ -> List.of(), (_, _, _) -> { }, (_, _, _, _) -> {
                        lost.set(true);
                        return true;
                    }));
            assertInstanceOf(HistoryMigrator.CommitOutcomeUnknown.class, unknown);
            assertEquals("08006", unknown.getSQLState());
            real.rollback();
        }
        assertEquals(0, attempts());
    }
}
