// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.jspecify.annotations.Nullable;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The link checks: a symbolic link or a reparse point is refused by every read, never followed; and the check of a path a person gave. */
@VeridgerKind("UNIT")
class PathGuardsTest {
    /** A fake identity that is the same on every host: the content of the file, read past a fault file system. */
    private static final PathGuards.FileKeys KEYS = (file, _) -> Files.readString(FaultFileSystem.real(file), StandardCharsets.ISO_8859_1);

    @Test
    @VeridgerCase("CF-TC-UNIT-0287")
    void theThreeChecks() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path folder = files.path("/folder");
            files.add(folder, true);
            Path file = files.path("/file");
            files.add(file, false);
            Path link = files.path("/link");
            files.add(link, false).link = true;
            Path junction = files.path("/junction");
            files.add(junction, true).other = true;

            assertTrue(PathGuards.requireNotLink(file).isRegularFile());
            assertTrue(PathGuards.readPlainIfPresent(folder).orElseThrow().isDirectory());
            assertTrue(PathGuards.readPlainIfPresent(files.path("/missing")).isEmpty());
            assertTrue(PathGuards.requirePlainDirectory(folder).isDirectory());
            for (Path refused : new Path[] {link, junction}) {
                assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.requireNotLink(refused)).getMessage().contains("symbolic link or reparse point"));
                assertThrows(FileSystemException.class, () -> PathGuards.readPlainIfPresent(refused));
                assertThrows(FileSystemException.class, () -> PathGuards.requirePlainDirectory(refused));
            }
            assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.requirePlainDirectory(file)).getMessage().contains("not a directory"));
            assertThrows(NoSuchFileException.class, () -> PathGuards.requireNotLink(files.path("/missing")));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0288")
    void theFoldersAboveAPath(@TempDir Path temp) throws IOException {
        Path file = Files.writeString(temp.resolve("plain-file"), "data");
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
                InMemoryFileSystem relative = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withRelativePathsAsTheyAre()) {
            files.add(files.path("/"), true);
            files.add(files.path("/etc"), true);
            files.add(files.path("/etc/link"), true).link = true;
            files.add(files.path("/etc/junction"), true).other = true;
            relative.add(relative.path("dir"), true);
            relative.add(relative.path("file"), false);

            assertDoesNotThrow(() -> PathGuards.requireNoLinkAncestors(temp.toAbsolutePath().getRoot()));
            assertDoesNotThrow(() -> PathGuards.requireNoLinkAncestors(temp.resolve("not-yet-created").resolve("leaf.txt")));
            assertDoesNotThrow(() -> PathGuards.requireNoLinkAncestors(files.path("/etc/new/leaf")));
            assertDoesNotThrow(() -> PathGuards.requireNoLinkAncestors(relative.path("dir/leaf")));
            assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.requireNoLinkAncestors(file.resolve("child.txt"))).getMessage().contains("not a directory"));
            assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.requireNoLinkAncestors(relative.path("file/leaf"))).getMessage().contains("not a directory"));
            assertThrows(FileSystemException.class, () -> PathGuards.requireNoLinkAncestors(files.path("/etc/link/leaf")));
            assertThrows(FileSystemException.class, () -> PathGuards.requireNoLinkAncestors(files.path("/etc/junction/a/leaf")));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0289")
    void userPathIsTheOneCheckOfAGivenPath(@TempDir Path temp) {
        for (String refused : new @Nullable String[] {null, "", "   ", "a\0b", "\\\\host\\share\\x", "//host/share/x", "\\/host/share",
                "/\\host/share", " \\\\?\\C:\\x", "\\\\.\\pipe\\x", "C:", "c:foo", "x/NUL", "NUL .ndjson", "con.txt",
                "dir/LPT9   ", "a\\COM1.log", "CONIN$", "out/conout$.txt", "COM¹", "lpt³.log", "NUL:stream",
                "nul.", "x/AUX . log", "report.txt:hidden", "dir:stream/x", "out/file.ndjson:$DATA", "x/C:y", "COM0", "lpt0.txt",
                "\\??\\C:\\x", "/??/UNC/host/share", "\\??", "CLOCK$", "x/clock$.txt", "report\u202Etxt.exe", "\u2066a/b",
                "a\u200F", "\u061Cx", " x", "x\n"}) {
            assertThrows(InvalidPathException.class, () -> PathGuards.userPath(refused), refused);
            assertThrows(InvalidPathException.class, () -> PathGuards.requireSafeText(refused), refused);
        }
        // the text of a pattern is no path of every host, and is checked by the same rule
        for (String refused : new String[] {"C:*.xml", "\\/*.xml", "//*.xml", "foo/*.xml:stream", "foo/CON:*.xml", "foo/NUL .*.xml"}) {
            assertThrows(InvalidPathException.class, () -> PathGuards.requireSafeText(refused), refused);
        }
        assertEquals("C:/reports/**/TEST-*.xml", PathGuards.requireSafeText("C:/reports/**/TEST-*.xml"));
        Path plain = temp.resolve("sub").resolve("..").resolve("out.ndjson");
        assertEquals(temp.resolve("out.ndjson").toAbsolutePath().normalize(), PathGuards.userPath(plain.toString()));
        // a relative path stays relative: the caller knows what it is relative to
        assertEquals(Path.of("evidence.txt"), PathGuards.userPath("sub/../evidence.txt"));
        assertEquals("CONSOLE.java", PathGuards.userPath("CONSOLE.java").getFileName().toString());
        assertEquals("COM10.txt", PathGuards.userPath("COM10.txt").getFileName().toString());
        assertEquals("CONINx", PathGuards.userPath("CONINx").getFileName().toString());
        assertEquals("out.ndjson", PathGuards.userPath("C:/abs/out.ndjson").getFileName().toString());
        assertFalse(PathGuards.isDriveRelative("C:\\abs"));
        assertFalse(PathGuards.isDriveRelative("C:/abs"));
        assertFalse(PathGuards.isDriveRelative("1:foo"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0290")
    void refusesTheSameEdgeCharactersInEveryLanguage() {
        IntStream edges = IntStream.of(0x1680, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000, 0xFEFF);
        edges = IntStream.concat(edges, IntStream.rangeClosed(0x00, 0x20));
        edges = IntStream.concat(edges, IntStream.rangeClosed(0x7F, 0xA0));
        edges = IntStream.concat(edges, IntStream.rangeClosed(0x2000, 0x200A));
        edges.forEach(code -> {
            String edge = Character.toString(code);
            for (String refused : new String[] {edge + "out.ndjson", "out.ndjson" + edge}) {
                assertThrows(InvalidPathException.class, () -> PathGuards.requireSafeText(refused), "U+" + Integer.toHexString(code));
            }
            if (code != 0) {
                assertEquals("a" + edge + "b", PathGuards.requireSafeText("a" + edge + "b"));
            }
        });
        for (String accepted : new String[] {"\u200Bx", "\u180Ex", "..dir/x"}) {
            assertEquals(accepted, PathGuards.requireSafeText(accepted));
        }
        for (String device : new String[] {"sub/NUL.\na/out.ndjson", "sub/con .a\nb/x"}) {
            assertTrue(assertThrows(InvalidPathException.class, () -> PathGuards.requireSafeText(device)).getMessage().contains("device name"));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0291")
    void userPathStepsBackOverPlainFoldersOnly(@TempDir Path temp) throws IOException {
        Path outside = Files.createDirectories(temp.resolve("outside").resolve("deep"));
        Files.writeString(temp.resolve("outside").resolve("secret.txt"), "secret");
        Path base = Files.createDirectories(temp.resolve("base").resolve("plain")).getParent();
        Files.writeString(base.resolve("file.txt"), "x");
        LinkFixtures.directoryLink(base.resolve("junc"), outside);

        String separator = temp.getFileSystem().getSeparator();
        for (String refused : new String[] {"junc/../secret.txt", "junc/../../outside/secret.txt", "junc/..", "junc/./../file.txt",
                "plain/../junc/../file.txt", "missing/../junc/../file.txt", "file.txt/../plain"}) {
            for (String spelled : new String[] {refused, refused.replace("/", separator), refused.replace("/", "//")}) {
                InvalidPathException thrown = assertThrows(InvalidPathException.class, () -> PathGuards.userPath(base + separator + spelled), spelled);
                assertTrue(thrown.getMessage().contains("steps back over"), spelled);
            }
        }
        for (String kept : new String[] {"plain/../file.txt", "missing/deeper/../../file.txt", "plain/./../missing/../file.txt"}) {
            assertEquals(base.resolve("file.txt"), PathGuards.userPath(base + separator + kept), kept);
        }
        PathGuards.LinkException link = assertThrows(PathGuards.LinkException.class, () -> PathGuards.requirePlainStepsBack(base.resolve("junc").resolve("..")));
        assertTrue(link.getMessage().contains("junc"));
        assertEquals(base.resolve("junc"), PathGuards.userPath(base + separator + "junc"), "a link that stays in the path is left to the next check");
        Path root = temp.toAbsolutePath().getRoot();
        assertEquals(root.resolve("x"), PathGuards.userPath(root + ".." + separator + "x"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0292")
    void requirePlainDirectoriesChecksEverySegment() {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            files.add(files.path("/"), true);
            files.add(files.path("/a"), true);
            files.add(files.path("/a/b"), true);
            files.add(files.path("/a/link"), true).link = true;
            files.add(files.path("/a/junction"), true).other = true;
            files.add(files.path("/a/file"), false);

            assertDoesNotThrow(() -> PathGuards.requirePlainDirectories(files.path("/a/b"), true));
            assertDoesNotThrow(() -> PathGuards.requirePlainDirectories(files.path("/a/b/new/deeper"), false));
            assertThrows(NoSuchFileException.class, () -> PathGuards.requirePlainDirectories(files.path("/a/b/new"), true));
            for (String refused : new String[] {"/a/link/x", "/a/junction", "/a/junction/x/y", "/a/file/x", "/a/link/../b",
                    "/a/junction/../b", "/a/b/../link/x", "/a/new/../link/x", "/a/new/../junction/../b"}) {
                assertThrows(FileSystemException.class, () -> PathGuards.requirePlainDirectories(files.path(refused), false), refused);
            }
            // a step back over a plain folder leads to its parent, and a single dot is no step
            assertDoesNotThrow(() -> PathGuards.requirePlainDirectories(files.path("/a/b/./../b"), true));
            assertThrows(FileSystemException.class, () -> PathGuards.requireNoLinkAncestors(files.path("/a/link/../leaf")));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0293")
    void readPlainFileReadsOnlyThePlainFileItNames(@TempDir Path temp) throws IOException {
        Path file = Files.writeString(temp.resolve("plain.txt"), "abc");
        Path outside = Files.createDirectories(temp.resolve("outside"));
        Files.writeString(outside.resolve("secret.txt"), "secret");
        Path link = temp.resolve("link");
        LinkFixtures.directoryLink(link, outside);

        assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8), PathGuards.readPlainFile(file, 3, KEYS));
        assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.readPlainFile(file, 2, KEYS)).getMessage().contains("larger than 2 bytes"));
        Path empty = Files.createFile(temp.resolve("empty.txt"));
        assertEquals(0, PathGuards.readPlainFile(empty, 0, KEYS).length);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> PathGuards.readPlainFile(empty, -1, KEYS)).getMessage().contains("maxBytes must not be negative"));
        assertThrows(IOException.class, () -> PathGuards.readPlainFile(outside, 10, KEYS));
        assertThrows(NoSuchFileException.class, () -> PathGuards.readPlainFile(temp.resolve("missing.txt"), 10, KEYS));
        assertThrows(FileSystemException.class, () -> PathGuards.readPlainFile(link.resolve("secret.txt"), 10, KEYS));
        assertThrows(IOException.class, () -> PathGuards.readPlainFile(link, 10, KEYS));
        assertThrows(FileSystemException.class, () -> PathGuards.readPlainFile(link.resolve("..").resolve("plain.txt"), 10, KEYS));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0294")
    void readPlainFileRefusesAFileThatWasSwappedIn(@TempDir Path temp) throws IOException {
        Path file = Files.writeString(temp.resolve("plain.txt"), "mine");
        // the same size as the file it replaces: only its identity tells them apart
        Path other = Files.writeString(temp.resolve("other.txt"), "them");
        FaultFileSystem swapsTheFile = new FaultFileSystem(FileSystems.getDefault())
                .before(FaultFileSystem.Operation.READ, path -> Files.move(other, path, StandardCopyOption.REPLACE_EXISTING));
        Path folder = Files.createDirectory(temp.resolve("folder"));
        Path below = Files.writeString(folder.resolve("plain.txt"), "mine");
        Path otherFolder = Files.createDirectory(temp.resolve("other-folder"));
        Files.writeString(otherFolder.resolve("plain.txt"), "them");
        FaultFileSystem swapsTheFolder = new FaultFileSystem(FileSystems.getDefault()).before(FaultFileSystem.Operation.READ, _ -> {
            Files.move(folder, temp.resolve("moved-away"));
            Files.move(otherFolder, folder);
        });

        for (Path swapped : new Path[] {swapsTheFile.wrap(file), swapsTheFolder.wrap(below)}) {
            assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.readPlainFile(swapped, 10, KEYS)).getMessage().contains("changed while it was opened"));
            assertEquals("them", Files.readString(FaultFileSystem.real(swapped)), "the file was swapped");
        }
    }

    // TODO-CASE a file of which the host tells no identity is not read
    @Test
    void aFileWithoutAnIdentityIsRefused(@TempDir Path temp) throws IOException {
        Path file = Files.writeString(temp.resolve("plain.txt"), "mine");
        PathGuards.FileKeys none = (_, _) -> null;

        assertTrue(assertThrows(FileSystemException.class, () -> PathGuards.readPlainFile(file, 10, none)).getMessage().contains("no key"));
        assertTrue(assertThrows(FileSystemException.class, () -> PlainFile.inspect(file, none)).getMessage().contains("no key"));
    }

    // TODO-CASE a path under another spelling of a folder leads into it where the volume folds names
    @Test
    void anotherSpellingOfAFolderLeadsIntoItWhereTheVolumeFoldsNames(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("folder"));
        Path spelled = temp.resolve("FOLDER");
        assumeTrue(Files.exists(spelled), "this volume tells the spellings apart");

        assertTrue(PathGuards.leadsInto(spelled.resolve("file"), folder));
        assertTrue(PathGuards.leadsInto(spelled, folder));
        assertTrue(PathGuards.leadsInto(spelled.resolve("missing").resolve("file"), folder.resolve("missing")));
    }

    // TODO-CASE a path leads into a folder that is still missing only when it is below its name
    @Test
    void aMissingFolderHoldsWhatIsBelowItsName(@TempDir Path temp) throws IOException {
        Path folder = temp.resolve("missing").resolve("folder");
        Files.createDirectory(temp.resolve("other"));

        assertTrue(PathGuards.leadsInto(folder, folder));
        assertTrue(PathGuards.leadsInto(folder.resolve("key"), folder));
        assertFalse(PathGuards.leadsInto(temp.resolve("missing"), folder));
        assertFalse(PathGuards.leadsInto(temp.resolve("other").resolve("key"), folder));
    }
}
