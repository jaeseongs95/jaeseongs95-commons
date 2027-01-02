// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class WindowsProgramsTest {

    // TODO-CASE The folder of the Windows tools is System32 below the absolute SystemRoot in any letter case.
    @Test
    void system32IsBelowSystemRoot(@TempDir Path root) {
        assertEquals(Optional.of(root.resolve("System32")), WindowsPrograms.system32(Map.of("SYSTEMROOT", root.toString())));
    }

    // TODO-CASE Without an absolute usable SystemRoot there is no folder of Windows tools.
    @Test
    void withoutAnAbsoluteSystemRootThereIsNone() {
        assertEquals(Optional.empty(), WindowsPrograms.system32(Map.of()));
        assertEquals(Optional.empty(), WindowsPrograms.system32(Map.of("SystemRoot", "relative")));
        assertEquals(Optional.empty(), WindowsPrograms.system32(Map.of("SystemRoot", " ")));
        assertEquals(Optional.empty(), WindowsPrograms.system32(Map.of("SystemRoot", "a\0b")));
    }
}
