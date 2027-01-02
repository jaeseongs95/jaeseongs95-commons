// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.process.ProcessAccount;

/**
 * Temporary files and folders that only their owner can use, made with the permissions from their first moment so that they never
 * exist with wider ones: {@code rw-------} (a file) and {@code rwx------} (a folder) where the file system has POSIX permissions
 * ({@link FileModes#creation}), and an owner-only ACL applied atomically at creation and settled against inherited exposure where
 * the file system has ACLs ({@link FileProtection.Restricted}). The kind of the file system is decided by {@link FileKind}, never
 * by the name of the operating system.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PrivateTemp {

    /**
     * A new empty file in {@code directory}, private to its owner from its first moment. The directory and every folder above it
     * must be plain folders ({@link PathGuards#requirePlainDirectories}).
     *
     * @param directory the folder the file is made in
     * @param prefix the start of the name
     * @param suffix the end of the name
     * @return the new file
     * @throws IOException when the folder or one above it is not a plain folder, or the file cannot be made private
     */
    public static Path file(Path directory, String prefix, String suffix) throws IOException {
        PathGuards.requirePlainDirectories(directory, true);
        FileSystem fileSystem = directory.getFileSystem();
        if (FileKind.of(directory).orElse(null) == FileKind.ACL) {
            FileProtection protection = ownerOnlyAcl(fileSystem);
            Path created = Files.createTempFile(directory, prefix, suffix, protection.creation(directory, false));
            return settleOrDelete(created, protection);
        }
        return Files.createTempFile(directory, prefix, suffix, FileModes.creation(directory, FileModes.PRIVATE));
    }

    /**
     * A new folder in {@code parent}, private to its owner from its first moment; the parent as for {@link #file}.
     *
     * @param parent the folder the new folder is made in
     * @param prefix the start of the name
     * @return the new folder
     * @throws IOException when the parent is not a plain folder, or the folder cannot be made private
     */
    public static Path directory(Path parent, String prefix) throws IOException {
        PathGuards.requirePlainDirectories(parent, true);
        FileSystem fileSystem = parent.getFileSystem();
        if (FileKind.of(parent).orElse(null) == FileKind.ACL) {
            FileProtection protection = ownerOnlyAcl(fileSystem);
            Path created = Files.createTempDirectory(parent, prefix, protection.creation(parent, true));
            return settleOrDelete(created, protection);
        }
        return Files.createTempDirectory(parent, prefix,
                FileModes.creation(parent, FileModes.PRIVATE_DIRECTORY));
    }

    /**
     * A new folder in the default temporary folder ({@code java.io.tmpdir}), private to its owner from its first moment; how it is
     * made private is decided by the volume of that folder. The host may name that folder through a link (macOS does, and so does
     * a moved folder of Windows), so the new folder is made in, and named by, the folder that the name leads to.
     *
     * @param prefix the start of the name
     * @return the new folder
     * @throws IOException when the folder cannot be made private
     */
    public static Path directory(String prefix) throws IOException {
        return directoryInDefault(Path.of(System.getProperty("java.io.tmpdir")), prefix);
    }

    /** As {@link #directory(String)} where {@code defaultFolder} is the default temporary folder. */
    static Path directoryInDefault(Path defaultFolder, String prefix) throws IOException {
        return verifyDefaultParent(directory(defaultFolder.toRealPath(), prefix));
    }

    static Path verifyDefaultParent(Path created) throws IOException {
        try (PendingCleanup cleanup = new PendingCleanup(created)) {
            Path parent = created.getParent();
            if (parent == null) {
                throw new FileSystemException(created.toString(), null, "temporary directory has no parent");
            }
            PathGuards.requirePlainDirectories(parent, true);
            PathGuards.requirePlainDirectory(created);
            cleanup.keep();
            return created;
        }
    }

    private static FileProtection ownerOnlyAcl(FileSystem fileSystem) throws IOException {
        return new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(fileSystem)));
    }

    private static Path settleOrDelete(Path created, FileProtection protection) throws IOException {
        try (PendingCleanup cleanup = new PendingCleanup(created)) {
            protection.settleNew(created);
            cleanup.keep();
            return created;
        }
    }

    private static final class PendingCleanup implements AutoCloseable {

        private @Nullable Path path;

        private PendingCleanup(Path path) {
            this.path = path;
        }

        private void keep() {
            this.path = null;
        }

        @Override
        public void close() throws IOException {
            if (path != null) {
                PinnedDirectory.discard(path);
            }
        }
    }
}
