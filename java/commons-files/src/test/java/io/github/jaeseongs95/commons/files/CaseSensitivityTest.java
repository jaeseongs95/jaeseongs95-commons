// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.spi.FileSystemProvider;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.CaseSensitivity.Verdict;
import io.github.jaeseongs95.commons.test.LinkFixtures;

@VeridgerKind("UNIT")
class CaseSensitivityTest {
    private static final String PREFIX = ".case-probe-test-";

    @TempDir
    Path work;

    /** The answer found without the code under test: make one file and ask for it again by the same name in the other case. */
    private Verdict oracle(Path directory) throws IOException {
        Path made = Files.createFile(directory.resolve("Oracle-Case.tmp"));
        try {
            return Files.exists(directory.resolve("oracle-case.tmp")) ? Verdict.INSENSITIVE : Verdict.SENSITIVE;
        } finally {
            Files.delete(made);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0610")
    void theFolderIsProbedAndTheAnswerIsTheFileSystemsOwn() throws IOException {
        Verdict expected = oracle(work);
        assertEquals(expected, new CaseSensitivity(PREFIX).probe(work));
        assertEquals(expected == Verdict.SENSITIVE, new CaseSensitivity(PREFIX).distinguishesCase(work));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0611")
    void aFolderWithEntriesIsProbedByTheirNamesWithoutWritingAnything() throws IOException {
        Verdict expected = oracle(work);
        Files.createDirectory(work.resolve("Alpha"));
        assertEquals(expected, CaseSensitivity.probeByExistingNames(work));
        try (Stream<Path> left = Files.list(work)) {
            assertEquals(List.of("Alpha"), left.map(path -> path.getFileName().toString()).toList());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0612")
    void anEmptyFolderIsAskedItselfAndIsLeftEmpty() throws IOException {
        Path empty = Files.createDirectory(work.resolve("empty"));

        Verdict verdict = new CaseSensitivity(PREFIX).probe(empty);

        assertEquals(oracle(work), verdict);
        try (Stream<Path> left = Files.list(empty)) {
            assertEquals(0, left.count());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0613")
    void theProbeFileLeavesTheTimeOfTheFoldersLastChangeAsItWas() throws IOException {
        Path folder = Files.createDirectory(work.resolve("untouched"));
        Files.setLastModifiedTime(folder, FileTime.from(Instant.parse("2020-01-02T03:04:05Z")));
        FileTime before = Files.getLastModifiedTime(folder);

        CaseSensitivity.probeByProbeFile(folder, PREFIX);

        assertEquals(before, Files.getLastModifiedTime(folder));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0614")
    void theProbeFileIsMadeInTheFolderAnswersLikeTheFileSystemAndIsDeleted() throws IOException {
        Path folder = Files.createDirectory(work.resolve("probed"));
        assertEquals(oracle(work), CaseSensitivity.probeByProbeFile(folder, PREFIX));
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(0, left.count(), "the probe file is gone");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0615")
    void aLocationThatIsAFileOrDoesNotExistYetIsProbedThroughTheNearestExistingFolder() throws IOException {
        Path file = Files.createFile(work.resolve("some.txt"));
        Verdict expected = oracle(work);
        CaseSensitivity probe = new CaseSensitivity(PREFIX);
        assertEquals(expected, probe.probe(file));
        assertEquals(expected, probe.probe(work.resolve("not").resolve("there").resolve("yet.txt")));
        assertEquals(expected, probe.probe(Path.of(work.toString(), "x", "..", ".")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0616")
    void theNearestExistingFolderIsTheFolderItselfOrTheFirstFolderAboveAFileOrANameThatIsNotThere() throws IOException {
        Path folder = Files.createDirectories(work.resolve("a").resolve("b"));
        Path file = Files.createFile(folder.resolve("c.txt"));
        assertEquals(folder, CaseSensitivity.nearestExistingFolder(folder));
        assertEquals(folder, CaseSensitivity.nearestExistingFolder(file));
        // a name below a file cannot be a folder: the walk goes on past the file
        assertEquals(folder, CaseSensitivity.nearestExistingFolder(file.resolve("below")));
        assertEquals(folder, CaseSensitivity.nearestExistingFolder(folder.resolve("x").resolve("y").resolve("z.txt")));
        assertEquals(work.resolve("a"), CaseSensitivity.nearestExistingFolder(work.resolve("a").resolve("gone").resolve("..").resolve("deeper")));
    }

    /** A link to a folder is followed, as {@code Files.isDirectory} follows it; a link to a folder that is not there is no folder. A junction where Windows refuses a symbolic link. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0617")
    void aLinkToAFolderIsFollowedAndALinkToNothingIsNotAFolder() throws IOException {
        Path target = Files.createDirectories(work.resolve("target"));
        Path linked = work.resolve("linked");
        LinkFixtures.directoryLink(linked, target);
        Path dangling = work.resolve("dangling");
        LinkFixtures.danglingDirectoryLink(dangling, work.resolve("nothing"));
        assertEquals(linked, CaseSensitivity.nearestExistingFolder(linked.resolve("not there")));
        assertEquals(work, CaseSensitivity.nearestExistingFolder(dangling.resolve("not there")));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0618")
    void onAnotherFileSystemTheNearestExistingFolderIsFoundThroughItsOwnProvider() throws IOException {
        Path zip = work.resolve("walk.zip");
        try (FileSystem fileSystem = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            Path folder = Files.createDirectories(fileSystem.getPath("/one/two"));
            Files.writeString(folder.resolve("f.txt"), "x");
            assertEquals(folder, CaseSensitivity.nearestExistingFolder(folder.resolve("f.txt")));
            assertEquals(folder, CaseSensitivity.nearestExistingFolder(folder.resolve("three").resolve("four")));
            assertEquals(fileSystem.getPath("/"), CaseSensitivity.nearestExistingFolder(fileSystem.getPath("/nowhere")));
        }
    }

    /** Two entries that differ by case only are there: the name in the other case exists, and it is another folder. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0619")
    void aFileSystemThatHoldsBothCasesOfANameIsFoundToKeepCase() throws IOException {
        try (FileSystem fileSystem = FileSystems.newFileSystem(URI.create("jar:" + work.resolve("case.zip").toUri()), Map.of("create", "true"))) {
            Files.createDirectories(fileSystem.getPath("/123/alpha"));
            Files.createDirectories(fileSystem.getPath("/123/Alpha"));
            CaseSensitivity probe = new CaseSensitivity(PREFIX);
            assertEquals(Verdict.SENSITIVE, probe.probe(fileSystem.getPath("/123/alpha")));
            assertTrue(probe.distinguishesCase(fileSystem.getPath("/123/alpha")));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0620")
    void whenNoNameHasALetterTheProbeFileAnswersAndIsDeleted() throws IOException {
        Path zip = work.resolve("digits.zip");
        try (FileSystem fileSystem = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            Path folder = Files.createDirectories(fileSystem.getPath("/123/456"));
            assertEquals(Verdict.UNKNOWN, CaseSensitivity.probeByExistingNames(folder));
            assertEquals(Verdict.SENSITIVE, new CaseSensitivity(PREFIX).probe(folder));
            try (Stream<Path> left = Files.list(folder)) {
                assertEquals(0, left.count());
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0621")
    void whenTheProbeCannotTellTheAnswerIsUnknownAndTheStrictSideIsTaken() throws IOException {
        Path zip = work.resolve("readonly.zip");
        try (FileSystem writable = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            Files.createDirectories(writable.getPath("/123/456"));
        }
        try (FileSystem readOnly = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("accessMode", "readOnly"))) {
            Path folder = readOnly.getPath("/123/456");
            CaseSensitivity probe = new CaseSensitivity(PREFIX);
            assertEquals(Verdict.UNKNOWN, probe.probe(folder));
            assertFalse(probe.distinguishesCase(folder), "an unknown case rule is not taken for a case-keeping one");
        }
    }

    /** Two folders of one volume may have two rules, so the answer of one is never given for the other. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0622")
    void aDefiniteAnswerIsRememberedForItsFolderOnlyAndAnUnknownOneIsNot() throws IOException {
        Path first = Files.createDirectory(work.resolve("first"));
        Path second = Files.createDirectory(work.resolve("second"));
        CaseSensitivity probe = new CaseSensitivity(folder -> folder.equals(first) ? Verdict.SENSITIVE : Verdict.INSENSITIVE);
        assertEquals(Verdict.SENSITIVE, probe.probe(first));
        assertEquals(Verdict.INSENSITIVE, probe.probe(second));
        assertEquals(Verdict.SENSITIVE, probe.probe(first.resolve("deeper").resolve("still")));

        AtomicInteger askedAgain = new AtomicInteger();
        CaseSensitivity unknown = new CaseSensitivity(_ -> {
            askedAgain.incrementAndGet();
            return Verdict.UNKNOWN;
        });
        assertEquals(Verdict.UNKNOWN, unknown.probe(first));
        assertEquals(Verdict.UNKNOWN, unknown.probe(first));
        assertEquals(2, askedAgain.get(), "an unknown answer is asked again, a later call may know");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0623")
    void aFolderThatWasAnsweredIsNotProbedAgain() throws IOException {
        Path folder = Files.createDirectory(work.resolve("first"));
        AtomicInteger probed = new AtomicInteger();
        CaseSensitivity probe = new CaseSensitivity(_ -> {
            probed.incrementAndGet();
            return Verdict.SENSITIVE;
        });

        probe.probe(folder);
        probe.probe(folder);
        probe.probe(folder.resolve("not").resolve("yet"));

        assertEquals(1, probed.get());
    }

    /** A name is keyed as NTFS compares names: the two cases of a letter are one key, written in lower case, and the Kelvin sign stays apart from the letter k. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0624")
    void theFoldKeysTheCasesOfALetterAsOneInLowerCaseAndKeepsTheKelvinSignApart() {
        assertEquals("k.txt", CaseSensitivity.folded("K.txt"));
        assertEquals("k.txt", CaseSensitivity.folded("k.txt"));
        assertEquals("café", CaseSensitivity.folded("CAFÉ"));
        String kelvinSign = Character.toString(0x212A); // looks like the letter K
        assertEquals(kelvinSign + ".txt", CaseSensitivity.folded(kelvinSign + ".txt"));
        assertNotEquals(CaseSensitivity.folded(kelvinSign), CaseSensitivity.folded("k"));
        assertEquals("\ud801\udc28", CaseSensitivity.folded("\ud801\udc00"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0625")
    void sameVolumeFailsClosedWhenFileStoresAreUnavailable() throws IOException {
        Path first = mock(Path.class);
        Path second = mock(Path.class);
        FileSystem system = mock(FileSystem.class);
        FileSystemProvider provider = mock(FileSystemProvider.class);
        when(first.getFileSystem()).thenReturn(system);
        when(second.getFileSystem()).thenReturn(system);
        when(system.provider()).thenReturn(provider);
        when(provider.getFileStore(any())).thenThrow(new IOException("store unavailable"));

        assertFalse(CaseSensitivity.sameVolume(first, second));
        assertFalse(CaseSensitivity.sameVolume(first, work));
        assertFalse(CaseSensitivity.sameVolume(work, second));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0227")
    void aFolderMadeAgainIsAskedAgain() throws IOException {
        try (java.nio.file.FileSystem files = com.google.common.jimfs.Jimfs.newFileSystem(com.google.common.jimfs.Configuration.unix())) {
            Path folder = Files.createDirectory(files.getPath("/folder"));
            java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
            CaseSensitivity probe = new CaseSensitivity(_ -> asked.incrementAndGet() == 1 ? CaseSensitivity.Verdict.SENSITIVE : CaseSensitivity.Verdict.INSENSITIVE);

            assertEquals(CaseSensitivity.Verdict.SENSITIVE, probe.probe(folder));
            assertEquals(CaseSensitivity.Verdict.SENSITIVE, probe.probe(folder));
            Files.delete(folder);
            Files.createDirectory(folder);

            assertEquals(CaseSensitivity.Verdict.INSENSITIVE, probe.probe(folder));
        }
    }

    // TODO-CASE A folder with another identity of the given keys is asked again, whatever its creation time, and one with the same identity is not.
    @Test
    void theGivenKeysTellAFolderMadeAnewFromTheOneThatWasAsked() {
        AtomicInteger asked = new AtomicInteger();
        AtomicInteger identity = new AtomicInteger(1);
        CaseSensitivity probe = new CaseSensitivity(_ -> {
            asked.incrementAndGet();
            return Verdict.SENSITIVE;
        }, (_, _) -> identity.get());

        probe.probe(work);
        probe.probe(work);
        assertEquals(1, asked.get());
        identity.set(2);
        probe.probe(work);

        assertEquals(2, asked.get());
    }
}
