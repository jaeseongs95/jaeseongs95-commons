// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** A program is found only where an executable file of its name is. */
@VeridgerKind("UNIT")
class HostShellsTest {
    @TempDir
    Path work;

    // TODO-CASE A program is found on the search path only as an executable file, and an entry that holds none is passed over.
    @Test
    void aProgramIsFoundOnlyWhereAnExecutableOfItsNameIs() throws IOException {
        Path empty = Files.createDirectory(work.resolve("empty"));
        Path bin = Files.createDirectory(work.resolve("bin"));
        Path program = Files.createFile(bin.resolve("tool.exe"));
        assertTrue(program.toFile().setExecutable(true));

        String path = empty + File.pathSeparator + bin;

        assertEquals(program, HostShells.onPath("tool", path).orElseThrow());
        assertEquals(program, HostShells.onPath("tool.exe", path).orElseThrow());
        assertFalse(HostShells.onPath("other", path).isPresent());
        assertFalse(HostShells.onPath("tool", empty.toString()).isPresent());
        assertFalse(HostShells.onPath("tool", "").isPresent());
    }
}
