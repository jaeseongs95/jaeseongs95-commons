// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.LinkFixtures;

@VeridgerKind("UNIT")
class FolderRemovalTest {

    @TempDir
    Path folder;

    // TODO-CASE a folder is removed with everything in it; a link in it or in its place is removed itself and its target stays
    @Test
    void aLinkIsRemovedAndNotFollowed() throws IOException {
        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path kept = Files.writeString(outside.resolve("kept"), "kept");
        Path removed = Files.createDirectory(folder.resolve("removed"));
        Files.writeString(Files.createDirectory(removed.resolve("inner")).resolve("file"), "file");
        LinkFixtures.directoryLink(removed.resolve("link"), outside);
        Path link = folder.resolve("link");
        LinkFixtures.directoryLink(link, outside);

        FolderRemoval.remove(removed);
        FolderRemoval.remove(link);
        FolderRemoval.remove(folder.resolve("absent"));

        assertFalse(Files.exists(removed, LinkOption.NOFOLLOW_LINKS));
        assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS));
        assertEquals("kept", Files.readString(kept));
    }

    // TODO-CASE a link above the removed path is refused and nothing behind it is deleted
    @Test
    void aLinkAboveThePathIsRefused() throws IOException {
        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path foreign = Files.writeString(Files.createDirectory(outside.resolve("below")).resolve("foreign"), "foreign");
        Path link = folder.resolve("link");
        LinkFixtures.directoryLink(link, outside);

        IOException refused = assertThrows(IOException.class, () -> FolderRemoval.remove(link.resolve("below")));

        assertTrue(refused.getMessage().contains("symbolic link or reparse point"));
        assertEquals("foreign", Files.readString(foreign));
    }

    // TODO-CASE a tree on a file system with secure directory streams is removed relative to the open folders, links not followed
    @Test
    void aTreeIsRemovedThroughOpenFolders() throws IOException {
        try (FileSystem files = Jimfs.newFileSystem(Configuration.unix())) {
            Path kept = Files.writeString(Files.createDirectory(files.getPath("/outside")).resolve("kept"), "kept");
            Path removed = Files.createDirectories(files.getPath("/removed/a/b"));
            Files.writeString(removed.resolve("file"), "x");
            Files.createSymbolicLink(files.getPath("/removed/a/link"), files.getPath("/outside"));

            FolderRemoval.remove(files.getPath("/removed"));

            assertFalse(Files.exists(files.getPath("/removed")));
            assertEquals("kept", Files.readString(kept));
        }
    }
}
