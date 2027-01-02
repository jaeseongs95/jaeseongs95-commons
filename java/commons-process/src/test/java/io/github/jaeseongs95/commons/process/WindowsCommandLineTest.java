// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

class WindowsCommandLineTest {

    // TODO-CASE A command with no word or with a NUL character in a word is refused.
    @Test
    void refusesInvalidCommandArguments() {
        assertThrows(IllegalArgumentException.class, () -> WindowsCommandLine.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> WindowsCommandLine.of(List.of("cmd", "a\0b")));
    }

    // TODO-CASE Quotes, backslashes and blanks in words are written so that the started program takes the same words apart.
    @Test
    void formatsComplexWindowsQuotingEdges() {
        List<String> command = List.of("C:\\Windows\\System32\\cmd.exe", "a\\\\\"b", "a\\\\ b", "\"", "\"\"", "\\\\ ", " ", "\t", "", "C:\\Program Files\\", "path\\");

        assertEquals("C:\\Windows\\System32\\cmd.exe " + "\"a\\\\\\\\\\\"b\" " + "\"a\\\\ b\" " + "\"\\\"\" " + "\"\\\"\\\"\" " + "\"\\\\ \" " + "\" \" " + "\"\t\" " + "\"\" "
                + "\"C:\\Program Files\\\\\" " + "path\\", WindowsCommandLine.of(command));
    }
}
