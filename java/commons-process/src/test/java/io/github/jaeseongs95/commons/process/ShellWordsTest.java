// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The texts are stored in configurations of hosts and in wrapper scripts, so they are asserted to the character. */
@VeridgerKind("UNIT")
class ShellWordsTest {
    /** The typographic single quotes, by number: as characters they can hardly be told from each other, from an apostrophe or from a comma. */
    private static final String LEFT_QUOTE = Character.toString(0x2018);
    private static final String RIGHT_QUOTE = Character.toString(0x2019);
    private static final String LOW_QUOTE = Character.toString(0x201A);
    private static final String REVERSED_QUOTE = Character.toString(0x201B);

    // TODO-CASE A POSIX word stays bare when it is safe and is single-quoted otherwise.
    @Test
    void aPosixWordIsQuotedOnlyWhenItNeedsIt() {
        assertEquals("/usr/bin/java", ShellWords.posix("/usr/bin/java"));
        assertEquals("a_b@c%d+e=f:g,h.i-j", ShellWords.posix("a_b@c%d+e=f:g,h.i-j"));
        assertEquals("'/opt/my app/it'\\''s$here/h.jar'", ShellWords.posix("/opt/my app/it's$here/h.jar"));
        assertEquals("''", ShellWords.posix(""));
    }

    // TODO-CASE A PowerShell literal doubles each character that ends a literal.
    @Test
    void aPowerShellLiteralDoublesEveryQuoteCharacter() {
        String given = "C:/it's " + LEFT_QUOTE + "a" + RIGHT_QUOTE + " " + LOW_QUOTE + "b" + REVERSED_QUOTE + " $x/h.jar";
        String literal = "'C:/it''s " + LEFT_QUOTE.repeat(2) + "a" + RIGHT_QUOTE.repeat(2) + " " + LOW_QUOTE.repeat(2) + "b" + REVERSED_QUOTE.repeat(2) + " $x/h.jar'";

        assertEquals(literal, ShellWords.powerShell(given));
    }

    // TODO-CASE A cmd word is put in double quotes.
    @Test
    void aCmdWordIsPutInDoubleQuotes() {
        assertEquals("\"C:/Program Files (x86)/java.exe\"", ShellWords.cmd("C:/Program Files (x86)/java.exe"));
        assertEquals("\"C:/a & b/h.jar\"", ShellWords.cmd("C:/a & b/h.jar"));
    }

    // TODO-CASE A word that cmd.exe would read as more than a word is refused.
    @ParameterizedTest
    @ValueSource(strings = {"C:\\100%\\x", "C:\\%PATH%\\x", "C:\\a\"b\\x", "C:\\!PATH!\\x"})
    void cmdRefusesWhatItCannotHold(String word) {
        assertThrows(IllegalArgumentException.class, () -> ShellWords.cmd(word));
    }

    // TODO-CASE A word with a line break or a NUL character is refused in every form.
    @ParameterizedTest
    @ValueSource(strings = {"/a\nb", "/a\rb", "/a\0b"})
    void aLineBreakOrANulIsRefusedInEveryForm(String word) {
        assertThrows(IllegalArgumentException.class, () -> ShellWords.posix(word));
        assertThrows(IllegalArgumentException.class, () -> ShellWords.powerShell(word));
        assertThrows(IllegalArgumentException.class, () -> ShellWords.cmd(word));
    }
}
