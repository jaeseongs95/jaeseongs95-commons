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
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A program is found only where an executable file of its name is. */
@VeridgerKind("UNIT")
class HostShellsTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0250")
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

    // TODO-CASE The shell of the system is /bin/sh and never one found on the path.
    @Test
    void theShellOfTheSystemIsBinShOnly() {
        HostShells.posix().ifPresent(shell -> assertEquals(Path.of("/bin/sh"), shell));
        assertEquals(Files.isExecutable(Path.of("/bin/sh")), HostShells.posix().isPresent());
    }

    // TODO-CASE The shell of a Git installation is found above the folder git names for its programs.
    @Test
    void theShellOfGitIsFoundAboveItsExecFolder() throws IOException {
        Path install = work.resolve("git-install");
        Path exec = Files.createDirectories(install.resolve("mingw64").resolve("libexec").resolve("git-core"));
        Path shell = Files.createFile(Files.createDirectories(install.resolve("usr").resolve("bin")).resolve("sh"));
        assertTrue(shell.toFile().setExecutable(true));

        assertEquals(shell, HostShells.shellAbove(exec).orElseThrow());
    }
}
