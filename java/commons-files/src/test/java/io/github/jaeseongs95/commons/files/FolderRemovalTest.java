// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.LinkFixtures;

@VeridgerKind("UNIT")
class FolderRemovalTest {

    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-UNIT-0276")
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

    // TODO-CASE A folder with read-only files is removed, and a read-only file behind a link in it keeps its content and its mark.
    @Test
    void readOnlyFilesAreRemovedAndThoseBehindALinkStayAsTheyWere() throws IOException {
        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path kept = Files.writeString(outside.resolve("kept"), "kept");
        FileModes.makeReadOnly(kept);
        Path removed = Files.createDirectory(folder.resolve("removed"));
        FileModes.makeReadOnly(Files.writeString(removed.resolve("closed"), "closed"));
        LinkFixtures.directoryLink(removed.resolve("link"), outside);

        try {
            FolderRemoval.remove(removed);

            assertFalse(Files.exists(removed, LinkOption.NOFOLLOW_LINKS));
            assertEquals("kept", Files.readString(kept));
            assertTrue(marked(kept), "the file behind the link is still read-only");
        } finally {
            FileModes.makeWritable(kept);
        }
    }

    private static boolean marked(Path file) throws IOException {
        if (FileKind.of(file).filter(FileKind.POSIX::equals).isPresent()) {
            return FileModes.PRIVATE_READ_ONLY.equals(PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        }
        return (Boolean) Files.getAttribute(file, "dos:readonly");
    }

    private static FileSystem dosFiles() {
        return Jimfs.newFileSystem(Configuration.windows().toBuilder().setAttributeViews("basic", "owner", "dos").build());
    }

    /** The system refuses the first deletion, as Windows refuses to delete what is read-only. */
    private static FaultFileSystem refusingOneDeletion(FileSystem files) {
        return new FaultFileSystem(files).before(FaultFileSystem.Operation.DELETE, path -> {
            throw new AccessDeniedException(path.toString());
        });
    }

    // TODO-CASE A file or folder whose deletion is refused for its read-only attribute is deleted once the attribute is cleared.
    @Test
    void theReadOnlyAttributeIsClearedWhenItKeepsAnEntry() throws IOException {
        try (FileSystem files = dosFiles()) {
            Path tree = Files.createDirectories(files.getPath("C:\\tree"));
            Files.setAttribute(Files.writeString(tree.resolve("closed"), "x"), "dos:readonly", true);

            FolderRemoval.remove(refusingOneDeletion(files).wrap(tree));

            assertFalse(Files.exists(tree));

            Path empty = Files.createDirectory(files.getPath("C:\\empty"));
            Files.setAttribute(empty, "dos:readonly", true);

            FolderRemoval.remove(refusingOneDeletion(files).wrap(empty));

            assertFalse(Files.exists(empty));
        }
    }

    // TODO-CASE A deletion refused for another reason than the read-only attribute stays a failure.
    @Test
    void anotherRefusalStaysAFailure() throws IOException {
        try (FileSystem files = dosFiles()) {
            Path file = Files.writeString(Files.createDirectories(files.getPath("C:\\work")).resolve("open"), "x");

            assertThrows(AccessDeniedException.class, () -> FolderRemoval.remove(refusingOneDeletion(files).wrap(file)));

            assertTrue(Files.exists(file));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0277")
    void aLinkAboveThePathIsRefused() throws IOException {
        Path outside = Files.createDirectory(folder.resolve("outside"));
        Path foreign = Files.writeString(Files.createDirectory(outside.resolve("below")).resolve("foreign"), "foreign");
        Path link = folder.resolve("link");
        LinkFixtures.directoryLink(link, outside);

        IOException refused = assertThrows(IOException.class, () -> FolderRemoval.remove(link.resolve("below")));

        assertTrue(refused.getMessage().contains("symbolic link or reparse point"));
        assertEquals("foreign", Files.readString(foreign));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0278")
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
