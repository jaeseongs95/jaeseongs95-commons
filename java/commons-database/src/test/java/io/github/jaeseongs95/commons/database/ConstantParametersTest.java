// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.veridger.adapter.junit5.VeridgerKind;

/** Every parameter that {@link ConstantParameters} names in a fragment is bound to the stored name of its constant. */
@VeridgerKind("UNIT")
class ConstantParametersTest {
    private enum State {
        OPEN, RESOLVED, CLOSED
    }

    private enum Scope {
        READ
    }

    private static final ConstantParameters PARAMETERS = new ConstantParameters("state", List.of(State.OPEN, State.RESOLVED));

    // TODO-CASE a constant is named by its enum and bound to its stored name, and several are a list of parameters
    @Test
    void aConstantIsBoundToItsName() {
        assertEquals(":state_State_OPEN, :state_State_RESOLVED", PARAMETERS.of(State.OPEN, State.RESOLVED));
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        Map<String, String> values = Map.of("state_State_OPEN", "OPEN", "state_State_RESOLVED", "RESOLVED");
        when(jdbc.sql("SELECT 1 FROM project")).thenReturn(spec);
        when(spec.params(values)).thenReturn(spec);

        assertSame(spec, PARAMETERS.binding(jdbc).sql("SELECT 1 FROM project"));
        verify(spec).params(values);
    }

    // TODO-CASE a constant that no statement binds is refused when the fragment is made, and so are a prefix that is no name and two constants of one parameter
    @Test
    void anUnboundConstantIsRefused() {
        assertEquals("Not a bound constant: " + Scope.class.getName() + ".READ", assertThrows(IllegalArgumentException.class, () -> PARAMETERS.of(Scope.READ)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> PARAMETERS.of(State.CLOSED));
        assertThrows(IllegalArgumentException.class, () -> new ConstantParameters("a b", List.of(State.OPEN)));
        assertThrows(IllegalArgumentException.class, () -> new ConstantParameters("state", List.of(State.OPEN, ConstantParametersTest.Other.State.OPEN)));
    }

    private static final class Other {
        private enum State {
            OPEN
        }
    }
}
