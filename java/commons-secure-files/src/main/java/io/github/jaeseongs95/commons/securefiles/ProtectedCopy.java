// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.function.UnaryOperator;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FreeSpace;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PosixAccess;

/**
 * A copy of a file that is no less protected than the file: a new file that has the owner, group and mode of the source from its first moment where there are permission
 * bits, and the access list of the source where there are access lists. It takes its name only when it is whole and flushed, and both files are reached through their
 * pinned folders, so no link leads it elsewhere.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ProtectedCopy {

    /**
     * Copies {@code source} to {@code target}, which must not be there.
     *
     * @param source a plain file
     * @param target the new file, in a folder that is there
     * @throws java.nio.file.FileAlreadyExistsException when something has the name of the target
     * @throws FileSystemException when the volume of the target has less room than the source, or the source grows or shrinks while it is copied
     * @throws IOException when it cannot be copied or its access cannot be given; no new file is left then
     */
    public static void copy(Path source, Path target) throws IOException {
        copy(source, target, FreeSpace.OF_THE_VOLUME, UnaryOperator.identity());
    }

    /** As {@link #copy(Path, Path)}, with the room of the volume and the stream that takes the bytes given, for a test. */
    static void copy(Path source, Path target, FreeSpace.Usable room, UnaryOperator<OutputStream> through) throws IOException {
        Path from = Objects.requireNonNull(source, "source").toAbsolutePath();
        Path to = Objects.requireNonNull(target, "target").toAbsolutePath();
        Path fromFolder = from.getParent();
        Path toFolder = to.getParent();
        if (fromFolder == null || toFolder == null) {
            throw new FileSystemException(source.toString(), target.toString(), "a root is no file to copy");
        }
        BasicFileAttributes attributes = PathGuards.requireNotLink(from);
        if (!attributes.isRegularFile()) {
            throw new FileSystemException(source.toString(), null, "not a regular file");
        }
        FreeSpace.require(toFolder, attributes.size(), room);
        FileKind kind = FileKind.of(from).orElse(null);
        NewFile file;
        if (kind == FileKind.POSIX) {
            file = NewFile.like(PosixAccess.read(from));
        } else {
            // with access lists the bytes are the caller's alone until the list of the source is on the file
            file = kind == FileKind.ACL ? NewFile.ownerOnly(toFolder) : NewFile.of(PinnedDirectory.NewFileMode.PRIVATE);
        }
        String sourceName = from.getFileName().toString();
        String targetName = to.getFileName().toString();
        try (PinnedDirectory in = PinnedDirectory.open(fromFolder); PinnedDirectory out = PinnedDirectory.open(toFolder)) {
            out.writeAtomic(targetName, file.over(AtomicFiles.Existing.NOTHING), stream -> in.copySizedTo(sourceName, through.apply(stream)));
            if (kind == FileKind.ACL) {
                boolean given = false;
                try {
                    AclAccess.set(to, AclAccess.read(from));
                    given = true;
                } finally {
                    if (!given) {
                        out.deleteIfExists(targetName);
                    }
                }
            }
        }
    }
}
