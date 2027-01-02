// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

/** The text of {@link SqlClauses} and {@link ReadProbes}. */
@VeridgerKind("UNIT")
class ClausesTest {
    // TODO-CASE the end of a row is the given time or, when the row began later, its beginning
    @Test
    void writesAnEndThatIsNotBeforeTheBeginning() {
        assertEquals("revoked_at = CASE WHEN created_at > :at THEN created_at ELSE :at END", SqlClauses.setNotBefore("revoked_at", "created_at", ":at"));
        assertThrows(IllegalArgumentException.class, () -> SqlClauses.setNotBefore("revoked_at = 1, x", "created_at", ":at"));
        assertThrows(IllegalArgumentException.class, () -> SqlClauses.setNotBefore("revoked_at", "1", ":at"));
        assertThrows(IllegalArgumentException.class, () -> SqlClauses.setNotBefore("revoked_at", "created_at", "now() "));
    }

    // TODO-CASE several tables are read with one statement in the order asked, and with a name that is no table nothing is sent
    @Test
    void readsSeveralTablesWithOneStatement() {
        JdbcClient jdbc = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
        ReadProbes.require(jdbc, List.of("project", "app.adr"));
        verify(jdbc).sql("SELECT COUNT(*) FROM project WHERE 1 = 0 UNION ALL SELECT COUNT(*) FROM app.adr WHERE 1 = 0");

        JdbcClient unasked = mock(JdbcClient.class);
        assertThrows(IllegalArgumentException.class, () -> ReadProbes.require(unasked, List.of("project", "Milestone Item")));
        assertThrows(IllegalArgumentException.class, () -> ReadProbes.require(unasked, List.of()));
        verify(unasked, never()).sql(anyString());
    }
}
