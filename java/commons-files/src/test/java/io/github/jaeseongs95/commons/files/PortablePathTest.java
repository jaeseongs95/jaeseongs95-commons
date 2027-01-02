// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.PortablePathException.Reason;
import io.github.jaeseongs95.commons.test.FileSystemFeatures;

@VeridgerKind("UNIT")
class PortablePathTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0724")
    void thePathOfAFileUnderTheWorkFolderIsItsNamesJoinedByTheSlashOnEveryMachine() throws Exception {
        Path file = Files.createDirectories(work.resolve("src").resolve("main")).resolve("App.java");
        PortablePath path = PortablePath.relativize(work, file);
        assertEquals("src/main/App.java", path.text());
        assertEquals(List.of("src", "main", "App.java"), path.names());
        assertEquals(path, PortablePath.of(work.relativize(file)));
        assertEquals(path, PortablePath.parse("src/main/App.java"));
        assertEquals("src/main/App.java", path.toString());
        assertEquals(file, path.resolveIn(work));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0725")
    void theWorkFolderItselfIsADotAndEveryRelativeSpellingOfItGivesIt() {
        assertEquals(PortablePath.ROOT, PortablePath.relativize(work, work));
        assertEquals(PortablePath.ROOT, PortablePath.relativize(work, work.resolve("a").resolve("..")));
        assertEquals(PortablePath.ROOT, PortablePath.of(Path.of("")));
        assertEquals(PortablePath.ROOT, PortablePath.of(Path.of(".")));
        assertEquals(PortablePath.ROOT, PortablePath.parse("."));
        assertEquals(".", PortablePath.ROOT.text());
        assertTrue(PortablePath.ROOT.isRoot());
        assertEquals(work, PortablePath.ROOT.resolveIn(work));
        assertEquals(Optional.empty(), PortablePath.ROOT.parent());
        assertEquals(Optional.empty(), PortablePath.ROOT.fileName());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0726")
    void aPathIsNormalizedBeforeItsNamesAreRead() {
        assertEquals("a/c", PortablePath.of(Path.of("a", ".", "b", "..", "c")).text());
        assertEquals("a/b", PortablePath.relativize(work, work.resolve("a").resolve("x").resolve("..").resolve("b")).text());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0727")
    void aPathOutsideTheWorkFolderOrAboveItIsRefused() {
        assertEquals(Reason.OUTSIDE_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.relativize(work, work.getParent())).reason());
        assertEquals(Reason.OUTSIDE_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.relativize(work, work.resolve("..").resolve("x"))).reason());
        // a sibling that shares a prefix of the folder's name is not under it
        Path sibling = work.resolveSibling(work.getFileName() + "-other").resolve("f");
        assertEquals(Reason.OUTSIDE_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.relativize(work, sibling)).reason());
        assertEquals(Reason.ESCAPES_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.of(Path.of("..", "x"))).reason());
        assertEquals(Reason.ESCAPES_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.of(Path.of("a", "..", "..", "x"))).reason());
        assertEquals(Reason.ABSOLUTE, assertThrows(PortablePathException.class, () -> PortablePath.of(work.resolve("x"))).reason());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0728")
    void theTextIsReadByTheSlashAndRefusesWhatWouldMeanSomethingElse() {
        assertEquals(Reason.EMPTY, reason(""));
        assertEquals(Reason.ABSOLUTE, reason("/a"));
        assertEquals(Reason.ABSOLUTE, reason("/"));
        assertEquals(Reason.EMPTY_PART, reason("a//b"));
        assertEquals(Reason.EMPTY_PART, reason("a/"));
        assertEquals(Reason.DOT_PART, reason("a/./b"));
        assertEquals(Reason.DOT_PART, reason("./a"));
        assertEquals(Reason.ESCAPES_ROOT, reason(".."));
        assertEquals(Reason.ESCAPES_ROOT, reason("a/../b"));
        assertEquals(Reason.NUL_CHARACTER, reason("a/b\u0000"));
        assertEquals(Optional.empty(), PortablePath.tryParse("a//b"));
        assertEquals(Optional.of(PortablePath.parse("a/b")), PortablePath.tryParse("a/b"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0729")
    void aBackslashIsALetterOfTheTextNotASeparator() {
        assertEquals(List.of("dir", "a\\b"), PortablePath.parse("dir/a\\b").names());
    }

    /** There a backslash separates and a colon names a drive or a stream: the text could reach a file it does not name. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0730")
    @ValueSource(strings = {"dir/a\\b", "a/b:c", "C:", "a/C:/b"})
    @EnabledIf(value = FileSystemFeatures.BACKSLASH_SEPARATES, disabledReason = "the texts are no names where a backslash separates")
    void aNameThatIsNoNameOnWindowsCannotBeResolvedThere(String text) {
        PortablePath path = PortablePath.parse(text);
        assertEquals(Reason.NOT_A_NAME_OF_THIS_FILE_SYSTEM, assertThrows(PortablePathException.class, () -> path.resolveIn(work)).reason());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0731")
    @ValueSource(strings = {"dir/a\\b", "a/b:c", "C:", "a/C:/b"})
    @DisabledIf(value = FileSystemFeatures.BACKSLASH_SEPARATES, disabledReason = "a backslash must be a letter of a name")
    void aBackslashAndAColonAreLettersOfANameWhereTheFileSystemTakesThem(String text) {
        PortablePath path = PortablePath.parse(text);
        Path expected = work;
        for (String name : path.names()) {
            expected = expected.resolve(name);
        }
        assertEquals(expected, path.resolveIn(work));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0732")
    void aPathIsResolvedInTheFileSystemOfTheWorkFolder() throws Exception {
        Path zip = work.resolve("p.zip");
        try (FileSystem fileSystem = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            Path root = Files.createDirectory(fileSystem.getPath("/w"));
            assertEquals(fileSystem.getPath("/w/a/b"), PortablePath.parse("a/b").resolveIn(root));
            assertEquals(fileSystem.getPath("/w/aux/nul."), PortablePath.parse("aux/nul.").resolveIn(root));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0733")
    void aPathIsMadeFromNamesAndComparedOnWholeNames() {
        PortablePath src = PortablePath.parse("src");
        assertTrue(src.covers(PortablePath.parse("src")));
        assertTrue(src.covers(PortablePath.parse("src/main/A.java")));
        assertFalse(src.covers(PortablePath.parse("srcx")));
        assertFalse(src.covers(PortablePath.parse("src2/A.java")));
        assertFalse(PortablePath.parse("src/main").covers(src));
        assertTrue(PortablePath.ROOT.covers(src));
        assertTrue(src.overlaps(PortablePath.parse("src/a")));
        assertTrue(PortablePath.parse("src/a").overlaps(src));
        assertFalse(PortablePath.parse("src/a").overlaps(PortablePath.parse("src/b")));
        assertEquals(PortablePath.parse("src/a"), src.child("a"));
        assertEquals(Optional.of(src), PortablePath.parse("src/a").parent());
        assertEquals(Optional.of(PortablePath.ROOT), src.parent());
        assertEquals(Optional.of("a"), PortablePath.parse("src/a").fileName());
        assertEquals(Reason.SEPARATOR_IN_NAME, assertThrows(PortablePathException.class, () -> src.child("a/b")).reason());
        assertEquals(Reason.SEPARATOR_IN_NAME, assertThrows(PortablePathException.class, () -> src.child("a\\b")).reason());
        assertThrows(PortablePathException.class, () -> src.child(".."));
        assertThrows(PortablePathException.class, () -> src.child(""));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0734")
    void theOrderIsTheOrderOfTheTextAndCaseIsNeverFolded() {
        List<PortablePath> sorted = Stream.of("b", "a/z", "a-b", "A", "a").map(PortablePath::parse).sorted().toList();
        assertEquals(List.of("A", "a", "a-b", "a/z", "b"), sorted.stream().map(PortablePath::text).toList());
        assertNotEquals(PortablePath.parse("A"), PortablePath.parse("a"));
        assertEquals(PortablePath.parse("a/b").hashCode(), PortablePath.of(Path.of("a", "b")).hashCode());
    }

    private static Reason reason(String text) {
        return assertThrows(PortablePathException.class, () -> PortablePath.parse(text), text).reason();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0295")
    void theReasonOfARefusalSurvivesSerialization() throws java.io.IOException, ClassNotFoundException {
        PortablePathException refused = org.junit.jupiter.api.Assertions.assertThrows(PortablePathException.class, () -> PortablePath.parse("../x"));
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(bytes)) {
            out.writeObject(refused);
        }
        try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
            org.junit.jupiter.api.Assertions.assertEquals(refused.reason(), ((PortablePathException) in.readObject()).reason());
        }
    }
}
