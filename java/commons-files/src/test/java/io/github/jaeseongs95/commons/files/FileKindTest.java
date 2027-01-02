// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** The attribute views of a volume decide its kind, per file system, per volume and per path. */
@VeridgerKind("UNIT")
class FileKindTest {

    private static Path existing(InMemoryFileSystem files, String name) {
        Path path = files.path(name);
        files.add(path, true);
        return path;
    }

    // TODO-CASE a volume is POSIX when its store supports posix (also with acl), else ACL when it supports acl, else neither
    @Test
    void theKindOfAVolume() throws IOException {
        record Volume(Set<String> views, Optional<FileKind> kind) {
        }
        for (Volume volume : List.of(new Volume(Set.of("posix", "acl"), Optional.of(FileKind.POSIX)), new Volume(Set.of("posix"), Optional.of(FileKind.POSIX)),
                new Volume(Set.of("acl"), Optional.of(FileKind.ACL)), new Volume(Set.of("basic", "dos"), Optional.empty()))) {
            InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(volume.views());

            assertEquals(volume.kind(), FileKind.of(Files.getFileStore(existing(files, "/v"))), volume.views().toString());
        }
    }

    // TODO-CASE a path that does not exist yet takes the kind of its nearest existing folder
    @Test
    void theKindOfAPathOfTheHost(@TempDir Path temp) throws IOException {
        Optional<FileKind> volume = FileKind.of(Files.getFileStore(temp));

        assertEquals(volume, FileKind.of(temp));
        assertEquals(volume, FileKind.of(temp.resolve("nested").resolve("missing.txt")));
        assertEquals(Files.getFileStore(temp).supportsFileAttributeView("dos"), FileKind.hasDosView(temp.resolve("nested")));
    }

    // TODO-CASE a store that cannot be read, or a path of which no part exists, is an error and never the kind of the file system as a whole
    @Test
    void aVolumeThatCannotBeKnownIsAnError() {
        try (InMemoryFileSystem unreadableFs = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(Set.of("acl")).withUnreadableStore();
                InMemoryFileSystem missingFs = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic")).withRelativePathsAsTheyAre()) {
            Path unreadable = existing(unreadableFs, "/var/data");
            // a path without a root of which no part exists: there is no folder whose volume could be asked
            Path missing = missingFs.path("ghost/file");

            for (Path path : List.of(unreadable, missing)) {
                assertThrows(IOException.class, () -> FileKind.of(path), path.toString());
                assertThrows(IOException.class, () -> FileKind.hasDosView(path), path.toString());
                assertThrows(IOException.class, () -> FileModes.creation(path, FileModes.PRIVATE), path.toString());
            }
            NoSuchFileException refused = assertThrows(NoSuchFileException.class, () -> FileKind.of(missing));
            assertTrue(refused.getMessage().contains("no part of the path exists"));
        }
    }

    // TODO-CASE the DOS view of a path is the one of its volume, not of its file system
    @Test
    void theDosViewOfAVolume() throws IOException {
        InMemoryFileSystem noDosVolume = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic", "acl"));
        InMemoryFileSystem dosVolume = new InMemoryFileSystem(Set.of("basic", "posix")).withStoreViews(Set.of("basic", "dos"));

        assertFalse(FileKind.hasDosView(existing(noDosVolume, "/v")));
        assertTrue(FileKind.hasDosView(existing(dosVolume, "/v")));
        assertTrue(FileKind.hasDosView(existing(dosVolume, "/v").resolve("not-yet")));
    }

    // TODO-CASE a part of a path that cannot be read is an error and not a missing part
    @Test
    void aPartThatCannotBeReadIsAnError(@TempDir Path temp) throws IOException {
        Path real = Files.createDirectory(temp.resolve("closed"));
        FaultFileSystem files = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.READ_ATTRIBUTES, real::equals);
        Path closed = files.wrap(real);

        for (Path path : List.of(closed, closed.resolve("missing.txt"))) {
            IOException refused = assertThrows(IOException.class, () -> FileKind.of(path), path.toString());
            assertFalse(refused instanceof NoSuchFileException);
            assertTrue(refused.getMessage().contains("simulated"));
            assertTrue(assertThrows(IOException.class, () -> FileKind.hasDosView(path)).getMessage().contains("simulated"));
        }
        assertEquals(FileKind.of(temp), FileKind.of(files.wrap(temp)), "a readable part is still known");
    }
}
