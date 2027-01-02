// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** A fact of an earlier step is there after it was made, and its absence names the step. */
@VeridgerKind("UNIT")
class StepFactTest {
    // TODO-CASE A fact nobody made fails with the name of the step that makes it, and a taken fact is gone.
    @Test
    void aMissingFactNamesItsStep() {
        StepFact<String> fact = new StepFact<>("the start of the server");

        AssertionError missing = assertThrows(AssertionError.class, fact::get);
        assertTrue(missing.getMessage().contains("the start of the server"), missing.getMessage());
        assertEquals(Optional.empty(), fact.take());

        fact.set("address");
        assertEquals("address", fact.get());
        assertEquals(Optional.of("address"), fact.take());
        assertThrows(AssertionError.class, fact::get);
    }
}
