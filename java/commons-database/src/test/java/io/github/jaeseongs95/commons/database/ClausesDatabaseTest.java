// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestSql;

/** {@link SqlClauses}, {@link ReadProbes} and {@link ConstantParameters} run on the database of the run. */
@DatabaseTest
@VeridgerKind("INT")
class ClausesDatabaseTest {
    private static final String TABLE = "clause_session";
    private static final String QUALIFIED = TestTables.SCHEMA + "." + TABLE;
    private static final LocalDateTime BEGAN = LocalDateTime.of(2026, 12, 10, 10, 0);

    private enum State {
        OPEN, CLOSED
    }

    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void rows(DatabaseLease lease) throws SQLException {
        connection = TestSql.connect(lease.owner());
        TestTables.ensureSchema(connection);
        TestTables.drop(connection, TABLE);
        jdbc = TestTables.jdbc(connection);
        String time = lease.product().columnTypes().timestampType();
        jdbc.sql("CREATE TABLE " + QUALIFIED + " (id INTEGER NOT NULL PRIMARY KEY, state " + lease.product().columnTypes().varcharType(16) + " NOT NULL, created_at "
                + time + " NOT NULL, revoked_at " + time + ")").update();
        jdbc.sql("INSERT INTO " + QUALIFIED + " (id, state, created_at) VALUES (1, 'OPEN', ?)").params(BEGAN).update();
    }

    @AfterEach
    void dropTable() throws SQLException {
        try (Connection closed = connection) {
            TestTables.drop(closed, TABLE);
        }
    }

    private LocalDateTime endedAt(LocalDateTime at) {
        jdbc.sql("UPDATE " + QUALIFIED + " SET " + SqlClauses.setNotBefore("revoked_at", "created_at", ":at") + " WHERE id = 1").param("at", at).update();
        return jdbc.sql("SELECT revoked_at FROM " + QUALIFIED + " WHERE id = 1").query(LocalDateTime.class).single();
    }

    // TODO-CASE a row ended after the clock was set back ends at the time it began, otherwise at the given time
    @Test
    void aRowDoesNotEndBeforeItBegan() {
        assertEquals(BEGAN, endedAt(BEGAN.minusSeconds(1)));
        assertEquals(BEGAN.plusSeconds(5), endedAt(BEGAN.plusSeconds(5)));
    }

    // TODO-CASE the read probe passes on tables that are there and fails on one that is not
    @Test
    void theReadProbeFailsWhereATableCannotBeRead() {
        ReadProbes.require(jdbc, List.of(QUALIFIED));
        ReadProbes.require(jdbc, List.of(QUALIFIED, QUALIFIED));
        assertThrows(DataAccessException.class, () -> ReadProbes.require(jdbc, List.of(QUALIFIED, TestTables.SCHEMA + ".no_such_table")));
    }

    // TODO-CASE a statement of a binding client finds its rows by the constants it names, also beside its own parameters
    @Test
    void theBoundConstantsAreTheStoredNames() {
        ConstantParameters states = new ConstantParameters("state", List.of(State.values()));
        List<Integer> open = states.binding(jdbc)
                .sql("SELECT id FROM " + QUALIFIED + " WHERE id = :id AND state IN (" + states.of(State.OPEN, State.CLOSED) + ")").param("id", 1)
                .query(Integer.class).stream().map(Objects::<Integer>requireNonNull).toList();
        assertEquals(List.of(1), open);
        assertEquals(List.of(), states.binding(jdbc).sql("SELECT id FROM " + QUALIFIED + " WHERE state = " + states.of(State.CLOSED)).query(Integer.class).list());
    }
}
