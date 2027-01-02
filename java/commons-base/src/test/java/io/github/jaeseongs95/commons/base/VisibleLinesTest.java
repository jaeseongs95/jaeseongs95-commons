// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The end of what a program wrote, without what a terminal would act on, and with the number of lines left out. */
@VeridgerKind("UNIT")
class VisibleLinesTest {

    // TODO-CASE The last lines that are not blank are kept without escape sequences, and the lines left out are counted.
    @Test
    void theLastLinesAreKeptAndTheRestIsCounted() {
        String log = "line\n".repeat(40) + "\nDATABASE_VERSION_TOO_OLD: the server is PostgreSQL 16\u001B[0m\r\n";
        List<String> expected = new ArrayList<>(Collections.nCopies(39, "line"));
        expected.add("DATABASE_VERSION_TOO_OLD: the server is PostgreSQL 16");

        assertEquals(new VisibleLines.Tail(expected, 1), VisibleLines.last(40, log));
    }

    // TODO-CASE The texts are read one after the other, and each control or format character and escape sequence becomes a space.
    @Test
    void whatATerminalActsOnBecomesSpaces() {
        VisibleLines.Tail tail = VisibleLines.last(3, "\u001B[31mred\u001B[0m", "a\tb\u202Ec\u0007\n \u200B \nlast  ");

        assertEquals(new VisibleLines.Tail(List.of(" red", "a b c", "last"), 0), tail);
    }

    // TODO-CASE No text gives no line, a limit of zero counts every line as left out, and a negative limit is refused.
    @Test
    void theEdgesOfTheLimit() {
        assertEquals(new VisibleLines.Tail(List.of(), 0), VisibleLines.last(5));
        assertEquals(new VisibleLines.Tail(List.of(), 2), VisibleLines.last(0, "a\nb"));
        assertThrows(IllegalArgumentException.class, () -> VisibleLines.last(-1, "a"));
    }
}
