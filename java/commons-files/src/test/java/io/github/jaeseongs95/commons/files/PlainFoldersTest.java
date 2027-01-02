// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.LinkFixtures;

@VeridgerKind("SEC")
class PlainFoldersTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-SEC-0154")
    void aFolderThatIsNotALinkIsPlain() throws IOException {
        Path folder = Files.createDirectory(work.resolve("folder"));

        assertTrue(PlainFolders.isPlainFolder(folder));
        assertTrue(PlainFolders.isPlainFolder(Files.readAttributes(folder, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0155")
    void aFileAndAMissingPathAreNotPlainFolders() throws IOException {
        Path file = Files.writeString(work.resolve("file.txt"), "x");

        assertFalse(PlainFolders.isPlainFolder(file));
        assertFalse(PlainFolders.isPlainFolder(work.resolve("missing")));
        assertFalse(PlainFolders.isPlainFolder(work.resolve("file.txt").resolve("below-a-file")));
    }

    /** The link is a symbolic link on Linux and macOS and a junction where Windows refuses the symbolic link: the JDK calls the junction a folder, and it is not a plain one. */
    @Test
    @VeridgerCase("CF-TC-SEC-0156")
    void aLinkToAFolderIsNotAPlainFolderWhateverKindItIs() throws IOException {
        Path target = Files.createDirectory(work.resolve("target"));
        Path link = work.resolve("link");
        LinkFixtures.directoryLink(link, target);

        assertTrue(LinkFixtures.isLink(link), "the link is there");
        assertFalse(PlainFolders.isPlainFolder(link));
        assertTrue(PlainFolders.isPlainFolder(target), "the folder it points at is still plain");
    }

    /** The kind the JDK calls a folder: made as a junction also where the account may make symbolic links. */
    @Test
    @VeridgerCase("CF-TC-SEC-0157")
    void aJunctionIsNotAPlainFolder() throws IOException {
        assertFalse(PlainFolders.isPlainFolder(LinkFixtures.junctionOrSkip(work.resolve("junction"), Files.createDirectory(work.resolve("target")))));
    }
}
