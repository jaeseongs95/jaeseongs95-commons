// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures.Kind;

class LinkFixturesTest {
    @TempDir
    Path work;

    @Test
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
    void aTargetThatIsNotAFolderIsAMistakeOfTheTestAndIsNamed() {
        Path missing = work.resolve("no-such-folder");
        assertTrue(assertThrows(IllegalArgumentException.class, () -> LinkFixtures.directoryLink(work.resolve("link"), missing)).getMessage().contains("no-such-folder"));
        assertThrows(IllegalArgumentException.class, () -> LinkFixtures.junction(work.resolve("link"), missing));
    }

    @Test
    void aMissingFolderForTheLinkIsAMistakeOfTheTestAndIsNotHiddenAsAnAssumption() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        assertThrows(java.nio.file.NoSuchFileException.class, () -> LinkFixtures.symbolicLink(work.resolve("no-folder").resolve("link"), target));
    }

    @Test
    void aDirectoryLinkToAFolderThatIsGoneIsStillALink() throws IOException {
        Path missing = work.resolve("gone");
        Path link = work.resolve("link");

        LinkFixtures.danglingDirectoryLink(link, missing);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.exists(link), "the link leads nowhere");
    }

    @Test
    void aJunctionIsALinkThatIsNotASymbolicLink() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        Files.writeString(target.resolve("inside.txt"), "z");

        Path link = LinkFixtures.junction(work.resolve("junction"), target);

        assertTrue(LinkFixtures.isLink(link));
        assertFalse(Files.isSymbolicLink(link));
        assertEquals("z", Files.readString(link.resolve("inside.txt")));
    }
}
