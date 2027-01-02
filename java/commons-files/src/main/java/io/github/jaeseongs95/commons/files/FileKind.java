// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

/**
 * What the volume of a path offers to say who may use it, decided by the attribute views of its file store: never by the name of the operating system, and never by the file system as a
 * whole (a volume has its own capabilities: a FAT32 volume or a network share on a host whose system volume has access lists).
 */
public enum FileKind {
    /** Permission bits: owner, group and mode. */
    POSIX,
    /** An access list and no permission bits. */
    ACL;

    /**
     * Returns the kind of the volume that holds {@code path}, or would hold it: the store of the path or of its nearest existing ancestor, climbing past a dangling link. Only a part that
     * is not there (a missing name, or a name below a file) makes the walk go up; a part that cannot be read is an error, so a folder this account may not look into is never passed over
     * for the volume of a folder above it.
     *
     * @param path the path
     * @return the kind, or empty when the volume has neither permission bits nor access lists
     * @throws NoSuchFileException when no part of the path exists
     * @throws IOException when a part of the path or its volume cannot be read
     */
    public static Optional<FileKind> of(Path path) throws IOException {
        return of(storeOf(path));
    }

    /**
     * Returns the kind of a file store: permission bits first, then an access list.
     *
     * @param store the file store
     * @return the kind, or empty when it has neither
     */
    public static Optional<FileKind> of(FileStore store) {
        Objects.requireNonNull(store, "store");
        if (store.supportsFileAttributeView("posix")) {
            return Optional.of(POSIX);
        }
        return store.supportsFileAttributeView("acl") ? Optional.of(ACL) : Optional.empty();
    }

    /** Whether the volume of the path has the DOS attribute view (the read-only flag of a file). */
    static boolean hasDosView(Path path) throws IOException {
        return storeOf(path).supportsFileAttributeView("dos");
    }

    private static FileStore storeOf(Path path) throws IOException {
        // Absolute: the parent of a relative path of one name is null, which would end the walk before the current folder.
        Path absolute = Objects.requireNonNull(path, "path").toAbsolutePath();
        for (Path cursor = absolute; cursor != null; cursor = cursor.getParent()) {
            if (PathGuards.attributesIfPresent(cursor, LinkOption.NOFOLLOW_LINKS).isEmpty()) {
                continue;
            }
            try {
                return Files.getFileStore(cursor);
            } catch (NoSuchFileException dangling) {
                System.getLogger(FileKind.class.getName()).log(System.Logger.Level.DEBUG, "A link leads nowhere; the folder above it is asked ({0})",
                        dangling.getClass().getSimpleName());
            }
        }
        throw new NoSuchFileException(absolute.toString(), null, "no part of the path exists, so its volume is not known");
    }
}
