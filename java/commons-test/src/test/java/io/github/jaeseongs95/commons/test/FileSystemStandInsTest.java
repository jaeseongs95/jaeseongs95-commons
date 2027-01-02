// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The two file system stand-ins fail and report what the test asked for, and nothing else. */
@VeridgerKind("UNIT")
class FileSystemStandInsTest {
    @TempDir
    Path work;

    // TODO-CASE A fault on an operation fails that operation on the chosen paths and is recorded, while others act on the real files.
    @Test
    void aFaultFailsTheOperationOnTheChosenPaths() throws IOException {
        FaultFileSystem faults = new FaultFileSystem(work.getFileSystem()).failing(FaultFileSystem.Operation.WRITE, path -> path.endsWith("bad"));
        Path bad = faults.wrap(work.resolve("bad"));

        assertThrows(IOException.class, () -> Files.writeString(bad, "x"));
        Files.writeString(faults.wrap(work.resolve("good")), "x");

        assertEquals("x", Files.readString(work.resolve("good")));
        assertFalse(Files.exists(work.resolve("bad")));
        assertEquals("WRITE bad", faults.calls().getFirst());
    }

    // TODO-CASE A path can be reported as a link that is not followed.
    @Test
    void aPathCanBeReportedAsALink() throws IOException {
        Path file = Files.createFile(work.resolve("file"));
        FaultFileSystem faults = new FaultFileSystem(work.getFileSystem()).links(_ -> true);

        assertTrue(Files.readAttributes(faults.wrap(file), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isSymbolicLink());
        assertFalse(Files.isSymbolicLink(file));
    }

    // TODO-CASE The in-memory file system records changes to a node, refuses a missing path and what it does not implement.
    @Test
    void theInMemoryFileSystemRecordsAndRefuses() throws IOException {
        InMemoryFileSystem memory = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
        InMemoryFileSystem.Node node = memory.add(memory.path("/a"), false);

        Files.getFileAttributeView(memory.path("/a"), PosixFileAttributeView.class).setPermissions(PosixFilePermissions.fromString("rw-------"));

        assertEquals(1, node.permissionChanges);
        assertEquals(PosixFilePermissions.fromString("rw-------"), node.permissions);
        assertThrows(NoSuchFileException.class, () -> Files.readAttributes(memory.path("/b"), BasicFileAttributes.class));
        assertThrows(UnsupportedOperationException.class, () -> Files.move(memory.path("/a"), memory.path("/c")));
        memory.withUnreadableStore();
        assertThrows(IOException.class, () -> Files.getFileStore(memory.path("/a")));
    }
}
