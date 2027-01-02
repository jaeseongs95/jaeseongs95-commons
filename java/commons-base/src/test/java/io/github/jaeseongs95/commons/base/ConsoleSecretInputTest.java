// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.Console;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** A secret is typed at a terminal or not read at all. */
@VeridgerKind("UNIT")
class ConsoleSecretInputTest {

    // TODO-CASE Without an interactive terminal the input is refused instead of read.
    @Test
    void refusesWhenNotATerminal() {
        Console console = System.console();
        assumeFalse(console != null && console.isTerminal(), "test JVM is attached to a terminal");

        SecretInputException refused = assertThrows(SecretInputException.class, () -> new ConsoleSecretInput().read("prompt"));
        assertEquals(SecretInputException.Reason.NO_TERMINAL, refused.reason());
    }
}
