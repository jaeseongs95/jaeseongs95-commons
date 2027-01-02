// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class WindowsCommandLineTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0383")
    void refusesInvalidCommandArguments() {
        assertThrows(IllegalArgumentException.class, () -> WindowsCommandLine.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> WindowsCommandLine.of(List.of("cmd", "a\0b")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0384")
    void formatsComplexWindowsQuotingEdges() {
        List<String> command = List.of("C:\\Windows\\System32\\cmd.exe", "a\\\\\"b", "a\\\\ b", "\"", "\"\"", "\\\\ ", " ", "\t", "", "C:\\Program Files\\", "path\\");

        assertEquals("C:\\Windows\\System32\\cmd.exe " + "\"a\\\\\\\\\\\"b\" " + "\"a\\\\ b\" " + "\"\\\"\" " + "\"\\\"\\\"\" " + "\"\\\\ \" " + "\" \" " + "\"\t\" " + "\"\" "
                + "\"C:\\Program Files\\\\\" " + "path\\", WindowsCommandLine.of(command));
    }
}
