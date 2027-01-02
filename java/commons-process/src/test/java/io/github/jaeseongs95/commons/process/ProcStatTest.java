// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The procfs stat reader that tells a zombie or dead child from a living one where ProcessHandle#isAlive still says true. */
class ProcStatTest {

    private static boolean hasProcfs() {
        Path stat = Path.of("/proc", "self", "stat");
        return stat.isAbsolute() && Files.isRegularFile(stat);
    }

    // TODO-CASE The state after the last closing parenthesis of a stat line says zombie or dead.
    @ParameterizedTest
    @ValueSource(strings = {"42 (java) Z 1 2 3", "42 (java) X 1 2 3", "42 (java) x 1 2 3", "42 (worker (sub) #1) Z 1 2", "42 (worker (sub) #1)\t\nZ 1 2", ") Z", "(a)Z"})
    void zombieOrDeadStates(String stat) {
        assertTrue(ProcStat.isZombieOrDeadStat(stat));
    }

    // TODO-CASE A living state, a state inside the command name, or no state is not zombie or dead.
    @ParameterizedTest
    @ValueSource(strings = {"42 (java) S 1 2 3", "42 (java) R 1 2 3", "42 (java) D 1 2 3", "42 (java) T 1 2 3", "42 (Z) S 1 2 3", "", "42 no-parens Z", "42 (java)   ",
        "42 (java)"})
    @NullSource
    void otherStates(String stat) {
        assertFalse(ProcStat.isZombieOrDeadStat(stat));
    }

    // TODO-CASE A procfs root is read only when it has its own entry; a missing process follows the flag and an unreadable one is not dead.
    @Test
    void readsAProcRoot(@TempDir Path procRoot) throws IOException {
        assertFalse(ProcStat.isZombieOrDead(procRoot, 123, true), "no procfs");
        Files.createDirectories(procRoot.resolve("self"));
        Files.writeString(procRoot.resolve("self").resolve("stat"), "1 (self) R 0\n", StandardCharsets.ISO_8859_1);
        Files.write(Files.createDirectories(procRoot.resolve("500")).resolve("stat"),
                new byte[] {'5', '0', '0', ' ', '(', (byte) 0xFF, (byte) 0xFE, (byte) 0x80, ')', ' ', 'Z', ' ', '1', '\n'});
        Files.writeString(Files.createDirectories(procRoot.resolve("501")).resolve("stat"), "501 (chrome) S 1\n", StandardCharsets.ISO_8859_1);
        Files.createDirectories(procRoot.resolve("502").resolve("stat"));

        assertTrue(ProcStat.isZombieOrDead(procRoot, 999, true));
        assertFalse(ProcStat.isZombieOrDead(procRoot, 999, false));
        assertTrue(ProcStat.isZombieOrDead(procRoot, 500, false));
        assertFalse(ProcStat.isZombieOrDead(procRoot, 501, true));
        assertFalse(ProcStat.isZombieOrDead(procRoot, 502, true), "a stat that cannot be read");
        assertFalse(ProcStat.isZombieOrDead(procRoot, 0, true));
        assertFalse(ProcStat.isZombieOrDead(procRoot, -5, true));
    }

    // TODO-CASE A procfs root that is not absolute is no procfs, whatever files are below it.
    @Test
    void aRootThatIsNotAbsoluteIsNoProcfs() throws IOException {
        Path procRoot = Files.createTempDirectory(Path.of(""), "proc");
        try {
            Files.writeString(Files.createDirectory(procRoot.resolve("self")).resolve("stat"), "1 (self) R 0\n");
            assertFalse(procRoot.isAbsolute());
            assertFalse(ProcStat.isZombieOrDead(procRoot, 999, true));
        } finally {
            try (Stream<Path> walk = Files.walk(procRoot)) {
                for (Path each : walk.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(each);
                }
            }
        }
    }

    // TODO-CASE On the host a missing process is dead only where there is a procfs, and this process is not dead.
    @Test
    void readsTheProcfsOfTheHost() {
        assertEquals(hasProcfs(), ProcStat.isZombieOrDead(Long.MAX_VALUE, true));
        assertFalse(ProcStat.isZombieOrDead(Long.MAX_VALUE, false));
        assertFalse(ProcStat.isZombieOrDead(ProcessHandle.current().pid(), true));
        assertFalse(ProcStat.isZombieOrDead(0, true));
    }

    // TODO-CASE The account of a process is the owner of its procfs entry, and a process with no entry has none.
    @Test
    void theAccountOfAProcessIsTheOwnerOfItsEntry(@TempDir Path folder) throws IOException {
        Assumptions.assumeTrue(hasProcfs(), "needs a procfs");

        assertEquals(Optional.of(Files.getOwner(folder).getName()), ProcStat.ownerOf(ProcessHandle.current().pid()));
        assertEquals(Optional.empty(), ProcStat.ownerOf(Long.MAX_VALUE));
    }
}
