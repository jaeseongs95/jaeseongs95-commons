// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.LinkFixtures;

/** Where a run's program is looked for read from the system's own idea of a path so it holds on every operating system. */
@VeridgerKind("UNIT")
class ProgramLocatorTest {
    private final ProgramLocator locator = new ProgramLocator();

    @Test
    @VeridgerCase("CF-TC-UNIT-0898")
    void aRelativePathIsLookedForFromTheRootAndNormalised(@TempDir Path root) {
        assertEquals(root.resolve("tools").resolve("run").toString(), locator.locate(Path.of("tools", "run").toString(), root));
        assertEquals(root.resolve("gradlew").toString(), locator.locate(Path.of(".", "gradlew").toString(), root), "./gradlew is the root's own gradlew");
        assertEquals(root.resolve("gradlew").toString(), locator.locate(Path.of("sub", "..", "gradlew").toString(), root), "dots in the middle are removed");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0899")
    void aSlashIsASeparatorOnEverySystemSoASlashPathIsFoundFromTheRoot(@TempDir Path root) {
        assertEquals(root.resolve("tools").resolve("run").toString(), locator.locate("tools/run", root));
        assertEquals(root.resolve("gradlew").toString(), locator.locate("./gradlew", root));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0900")
    void aNameWithoutAPathAndAProgramWithARootAreLeftAsWritten(@TempDir Path root) {
        assertEquals("gradlew", locator.locate("gradlew", root), "the operating system's own search, not the root");
        assertEquals("gradlew.bat", locator.locate("gradlew.bat", root));
        String absolute = root.resolve("tool").toString();
        assertEquals(absolute, locator.locate(absolute, root));
        assertEquals("", locator.locate("", root));
    }

    /** A file the system would run: executable where files have permissions, any regular file elsewhere. */
    private static Path program(Path folder, String name) throws IOException {
        Path file = Files.writeString(Files.createDirectories(folder).resolve(name), "");
        assertTrue(file.toFile().setExecutable(true));
        return file;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0371")
    void aProgramIsTheFirstOfTheGivenSearchPathInAnyCaseOfTheVariableNames(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("first").resolve("tool"));
        Path first = program(root.resolve("second"), "tool");
        Path later = program(root.resolve("third"), "tool");
        String searched = String.join(File.pathSeparator, root.resolve("first").toString(), "relative", "", "\"" + root.resolve("second") + "\"", root.resolve("third").toString());

        assertEquals(Optional.of(first), locator.onPath("tool", Map.of("Path", searched)));
        assertEquals(List.of(first, later), locator.allOnPath(List.of("tool"), Map.of("PATH", searched)));
        assertEquals(Optional.empty(), locator.onPath("tool", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> locator.onPath("sub/tool", Map.of("PATH", searched)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0372")
    void theEndingsOfPathExtAreTriedInTheirOrderAndAFolderComesBeforeTheNameOrder(@TempDir Path root) throws IOException {
        Path command = program(root.resolve("one"), "tool.cmd");
        Path executable = program(root.resolve("two"), "tool.exe");
        Path other = program(root.resolve("two"), "other.exe");
        program(root.resolve("two"), "other");
        String searched = root.resolve("one") + File.pathSeparator + root.resolve("two");
        Map<String, String> environment = Map.of("PATH", searched, "PathExt", ".EXE;.CMD");

        assertEquals(Optional.of(command), locator.onPath("tool", environment));
        assertEquals(List.of(command, other, executable), locator.allOnPath(List.of("other", "tool"), environment));
    }

    // TODO-CASE A junction to a folder on the search path is not a program, and the program of a later folder is found.
    @Test
    void aJunctionToAFolderIsNotAProgram(@TempDir Path root) throws IOException {
        Path first = Files.createDirectories(root.resolve("first"));
        LinkFixtures.junctionOrSkip(first.resolve("tool"), Files.createDirectories(root.resolve("target")));
        Path real = program(root.resolve("second"), "tool");

        assertEquals(Optional.of(real), locator.onPath("tool", Map.of("PATH", first + File.pathSeparator + root.resolve("second"))));
    }

    // TODO-CASE A socket on the search path of a POSIX file system is not a program.
    @Test
    void aSocketIsNotAProgram(@TempDir Path root) throws IOException {
        Assumptions.assumeTrue(root.getFileSystem().supportedFileAttributeViews().contains("posix"), "needs POSIX file types");
        try (ServerSocketChannel socket = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            socket.bind(UnixDomainSocketAddress.of(root.resolve("tool")));

            assertEquals(Optional.empty(), locator.onPath("tool", Map.of("PATH", root.toString())));
        }
    }

    // TODO-CASE The java of this process is its command, and the launcher of java.home where the system tells no command.
    @Test
    void theJavaOfThisProcessIsItsCommandOrTheLauncherOfItsHome(@TempDir Path launchers) throws IOException {
        Path launcher = Files.createFile(launchers.resolve("java"));

        assertEquals(Optional.of(Path.of("given")), ProgramLocator.javaOf(Optional.of("given"), launchers));
        assertEquals(Optional.of(launcher), ProgramLocator.javaOf(Optional.empty(), launchers));
        assertEquals(Optional.empty(), ProgramLocator.javaOf(Optional.empty(), launchers.resolve("missing")));
        assertTrue(Files.isRegularFile(ProgramLocator.currentJava().orElseThrow()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0373")
    void aFileThatMayNotBeExecutedIsNotAProgram(@TempDir Path root) throws IOException {
        Assumptions.assumeTrue(root.getFileSystem().supportedFileAttributeViews().contains("posix"), "needs execute permissions");
        Files.writeString(root.resolve("tool"), "");

        assertEquals(Optional.empty(), locator.onPath("tool", Map.of("PATH", root.toString())));
    }
}
