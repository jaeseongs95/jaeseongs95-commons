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
        assertEquals("'C:/it''s \u2018\u2018a\u2019\u2019 \u201a\u201ab\u201b\u201b $x/h.jar'", ShellWords.powerShell("C:/it's \u2018a\u2019 \u201ab\u201b $x/h.jar"));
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
