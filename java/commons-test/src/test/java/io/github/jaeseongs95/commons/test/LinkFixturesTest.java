// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.lang.reflect.Proxy;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opentest4j.TestAbortedException;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
import io.github.jaeseongs95.commons.test.LinkFixtures.Kind;

@VeridgerKind("SEC")
class LinkFixturesTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-SEC-0165")
    void aDirectoryLinkShowsTheFolderItPointsAtWhateverKindWasMade() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        Files.writeString(target.resolve("inside.txt"), "x");
        Path link = work.resolve("link");

        Kind kind = LinkFixtures.directoryLink(link, target);

        assertTrue(Files.isDirectory(link));
        assertEquals("x", Files.readString(link.resolve("inside.txt")));
        assertEquals(target.toRealPath(), link.toRealPath());
        assertTrue(LinkFixtures.isLink(link));
        assertEquals(kind == Kind.SYMBOLIC_LINK, Files.isSymbolicLink(link), "the kind that is reported is the kind that is there");
        assertFalse(LinkFixtures.isLink(target));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0166")
    void aSymbolicLinkMayPointAtAFileOrAtNothing() throws IOException {
        Path file = Files.writeString(work.resolve("file.txt"), "y");
        Path toFile = LinkFixtures.symbolicLink(work.resolve("to-file"), file);
        Path dangling = LinkFixtures.symbolicLink(work.resolve("dangling"), work.resolve("missing"));

        assertTrue(Files.isSymbolicLink(toFile));
        assertEquals("y", Files.readString(toFile));
        assertTrue(Files.isSymbolicLink(dangling));
        assertFalse(Files.exists(dangling));
        assertTrue(LinkFixtures.isLink(dangling));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0167")
    void aTargetThatIsNotAFolderIsAMistakeOfTheTestAndIsNamed() {
        Path missing = work.resolve("no-such-folder");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LinkFixtures.directoryLink(work.resolve("link"), missing)).getMessage().contains("no-such-folder"));
        assertThrows(IllegalArgumentException.class, () -> LinkFixtures.junction(work.resolve("link"), missing));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0168")
    void aMissingFolderForTheLinkIsAMistakeOfTheTestAndIsNotHiddenAsAnAssumption() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        assertThrows(java.nio.file.NoSuchFileException.class, () -> LinkFixtures.symbolicLink(work.resolve("no-folder").resolve("link"), target));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0169")
    void aDirectoryLinkToAFolderThatIsGoneIsStillALink() throws IOException {
        Path missing = work.resolve("gone");
        Path link = work.resolve("link");

        LinkFixtures.danglingDirectoryLink(link, missing);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.exists(link), "the link leads nowhere");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0170")
    void aJunctionIsALinkThatIsNotASymbolicLink() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        Files.writeString(target.resolve("inside.txt"), "z");

        Path link = LinkFixtures.junctionOrSkip(work.resolve("junction"), target);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.isSymbolicLink(link));
        assertEquals("z", Files.readString(link.resolve("inside.txt")));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0015")
    @ValueSource(strings = {"a&ver", "b&md,INJECTED", "%TEMP%", "!OS!", "c^d", "a%PATH%", "a!b", "a^b", "with spaces"})
    void aJunctionHandlesShellMetacharactersWithoutCommandInjection(String folderName) throws IOException {
        Path injected = Path.of("INJECTED");
        boolean existedBefore = Files.exists(injected);
        Path target = Files.createDirectory(work.resolve("target-" + folderName));
        Files.writeString(target.resolve("inside.txt"), "safe");
        Path link = work.resolve("link-" + folderName);

        LinkFixtures.junctionOrSkip(link, target);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.isSymbolicLink(link));
        assertEquals("safe", Files.readString(link.resolve("inside.txt")));
        assertEquals(existedBefore, Files.exists(injected), "cmd metacharacters must not execute extra commands");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0171")
    void junctionPathValidationRejectsQuotesLineBreaksAndNul() {
        for (String bad : List.of("a\"b", "a\rb", "a\nb", "a\u0000b")) {
            Path fake = fakePath(bad);
            assertThrows(IllegalArgumentException.class, () -> LinkFixtures.requireSafeJunctionPath("link", fake));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0035")
    void aRefusedSymbolicLinkFailsTheTestUnlessTheNameSaysItMaySkip() throws IOException {
        Path file = Files.createFile(work.resolve("file"));
        FaultFileSystem noLinks = new FaultFileSystem(work.getFileSystem());
        Path link = noLinks.wrap(work.resolve("link"));

        assertThrows(IOException.class, () -> LinkFixtures.symbolicLink(link, noLinks.wrap(file)));
        assertThrows(TestAbortedException.class, () -> LinkFixtures.symbolicLinkOrSkip(link, noLinks.wrap(file)));
        assertFalse(Files.exists(work.resolve("link"), LinkOption.NOFOLLOW_LINKS), "a refused link leaves nothing");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0036")
    void aLinkWhereAFileIsIsAMistakeOfTheTest() throws IOException {
        Path target = Files.createFile(work.resolve("target"));
        // Where the machine refuses symbolic links, the refusal comes before the file that is in the way is looked at.
        LinkFixtures.symbolicLinkOrSkip(work.resolve("probe"), target);
        assertThrows(FileAlreadyExistsException.class, () -> LinkFixtures.symbolicLinkOrSkip(target, target));
        assertThrows(NoSuchFileException.class, () -> LinkFixtures.symbolicLinkOrSkip(work.resolve("missing").resolve("link"), target));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0037")
    void aFailedJunctionKeepsBothReasons() throws IOException {
        FaultFileSystem noLinks = new FaultFileSystem(work.getFileSystem());
        Path target = noLinks.wrap(Files.createDirectory(work.resolve("target")));
        String shell = shell("printed-by-the-shell", "exit /b 3", "exit 3").toString();

        IOException failure = assertThrows(IOException.class, () -> LinkFixtures.directoryLink(shell, noLinks.wrap(work.resolve("link")), target, true));

        assertTrue(failure.getMessage().contains("mklink /J failed (3)"), failure.getMessage());
        assertTrue(failure.getMessage().contains("printed-by-the-shell"), failure.getMessage());
        assertInstanceOf(UnsupportedOperationException.class, failure.getCause().getCause());
    }

    // TODO-CASE The program that makes a junction is started by its absolute path, never by its name alone.
    @Test
    void theCommandInterpreterIsNamedByItsAbsolutePath() {
        Assumptions.assumeTrue(HostShells.cmd().isPresent(), "this host has no cmd.exe");

        String interpreter = Objects.requireNonNull(LinkFixtures.commandInterpreter());
        assertTrue(Path.of(interpreter).isAbsolute(), interpreter);
    }

    // TODO-CASE Where there is no command interpreter, the failure says that this is why no junction was made.
    @Test
    void aHostWithNoCommandInterpreterSaysSo() throws IOException {
        FaultFileSystem noLinks = new FaultFileSystem(work.getFileSystem());
        Path target = noLinks.wrap(Files.createDirectory(work.resolve("target")));

        IOException failure = assertThrows(IOException.class, () -> LinkFixtures.directoryLink(null, noLinks.wrap(work.resolve("link")), target, true));

        assertTrue(failure.getMessage().contains("there is no cmd.exe"), failure.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0038")
    void anInterruptedJunctionIsThrownAndNotSkipped() throws IOException {
        FaultFileSystem noLinks = new FaultFileSystem(work.getFileSystem());
        Path target = noLinks.wrap(Files.createDirectory(work.resolve("target")));
        // Loops inside the shell itself, so that ending the shell ends everything.
        String shell = shell("looping", "for /l %%i in (1,0,2) do @rem", "while :; do :; done").toString();

        boolean interruptKept;
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> LinkFixtures.directoryLink(shell, noLinks.wrap(work.resolve("link")), target, true));
        } finally {
            interruptKept = Thread.interrupted();
        }
        assertTrue(interruptKept, "the interrupt is kept");
    }

    /** A script that stands for cmd.exe, in the language of the shell this host has. */
    private Path shell(String printed, String batch, String posix) throws IOException {
        if (HostShells.cmd().isPresent()) {
            return Files.writeString(work.resolve(printed + ".cmd"), "@echo off\r\necho " + printed + "\r\n" + batch + "\r\n");
        }
        Path script = Files.writeString(work.resolve(printed + ".sh"), "#!/bin/sh\necho " + printed + "\n" + posix + "\n");
        return Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
    }

    private static Path fakePath(String text) {
        Path[] holder = new Path[1];
        holder[0] = (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class}, (_, method, _) -> switch (method.getName()) {
            case "toAbsolutePath" -> holder[0];
            case "toString" -> text;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        return holder[0];
    }
}
