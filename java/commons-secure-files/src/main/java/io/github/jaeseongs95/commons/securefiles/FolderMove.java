// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.Serial;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FolderRemoval;
import io.github.jaeseongs95.commons.files.FreeSpace;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PosixAccess;

/**
 * The move of a folder of plain files, such as a folder of keys, that leaves the folder whole at one of the two places.
 *
 * <p>The folder is renamed where the file system can do that in one step, which keeps every file, owner, mode and access list. Across volumes it is copied into a staging
 * folder beside the new place, which takes the new name only when every file of it is the same as its original, and only then are the originals removed. A move that fails
 * leaves the old folder as it was. Something at the new place is refused, also an empty folder, so no file is ever replaced, and no link on the way leads the files elsewhere.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FolderMove {

    /** The changes of the file system, so that a test can make one of them fail. */
    public interface FileOps {

        /** The operations of the JDK and of this package. */
        FileOps SYSTEM = new FileOps() {
        };

        /**
         * Renames in one step.
         *
         * @param from what is renamed
         * @param to its new name
         * @throws AtomicMoveNotSupportedException when the two are not on one volume
         * @throws IOException when it cannot be renamed
         */
        default void rename(Path from, Path to) throws IOException {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        }

        /**
         * Makes a staging folder that is private to its owner from its first moment.
         *
         * @param above the folder it is made in
         * @param prefix the start of its name
         * @return the folder
         * @throws IOException when it cannot be made
         */
        default Path staging(Path above, String prefix) throws IOException {
            return PrivateTemp.directory(above, prefix);
        }

        /**
         * Copies a file to a name that is free, with the access of the source ({@link ProtectedCopy}).
         *
         * @param source the file
         * @param target the new file
         * @throws IOException when it cannot be copied
         */
        default void copy(Path source, Path target) throws IOException {
            ProtectedCopy.copy(source, target);
        }

        /**
         * Deletes a file or an empty folder.
         *
         * @param path what is deleted
         * @throws IOException when it cannot be deleted
         */
        default void delete(Path path) throws IOException {
            Files.delete(path);
        }

        /**
         * Returns the free bytes of a folder, which are looked at before a copy across volumes.
         *
         * @param folder an existing folder
         * @return the free bytes
         * @throws IOException when the volume cannot be asked
         */
        default long usableSpace(Path folder) throws IOException {
            return FreeSpace.OF_THE_VOLUME.bytes(folder);
        }
    }

    /** Both the folder and its new place are there: which of the two holds the files is not guessed. Nothing was changed. */
    public static final class BothExistException extends FileAlreadyExistsException {
        @Serial
        private static final long serialVersionUID = 1L;

        private BothExistException(Path from, Path to) {
            super(from.toString(), to.toString(), "both are there, so nothing was moved");
        }
    }

    /** The folder to move holds something that is no plain file; {@link #getFile()} names it. Nothing was changed. */
    public static final class NotPlainFileException extends FileSystemException {
        @Serial
        private static final long serialVersionUID = 1L;

        private NotPlainFileException(Path entry) {
            super(entry.toString(), null, "not a plain file in the folder to move");
        }
    }

    /**
     * The originals could not all be removed after the copy and could not be put back either. {@link #getOtherFile()}, the new place, holds a complete copy; the cause is
     * what stopped the removal, with what stopped the restore suppressed in it.
     */
    public static final class RestoreFailedException extends FileSystemException {
        @Serial
        private static final long serialVersionUID = 1L;

        private RestoreFailedException(Path from, Path to, Exception cause) {
            super(from.toString(), to.toString(), "the files could not be removed and the folder could not be restored; the second path holds a complete copy of them");
            initCause(cause);
        }
    }

    /**
     * A move that was made.
     *
     * @param from where the folder was
     * @param to where it is
     * @param stagingSuffix the suffix of the staging folder, as given to the move
     * @param files the operations, as given to the move
     */
    public record Moved(Path from, Path to, String stagingSuffix, FileOps files) {

        /**
         * Moves the folder back.
         *
         * @throws IOException as {@link FolderMove#move} does
         */
        public void undo() throws IOException {
            move(to, from, stagingSuffix, files);
        }
    }

    /**
     * Moves the folder {@code from} to {@code to}.
     *
     * @param from a plain folder that holds nothing but plain files
     * @param to the new place, where nothing is
     * @param stagingSuffix what follows the name of {@code to} in the name of the staging folder of a move across volumes; folders beside {@code to} whose names start with
     *                      both are what an interrupted run left and are removed
     * @param files the operations, {@link FileOps#SYSTEM} but in a test
     * @return the move, which can be taken back
     * @throws IllegalArgumentException when the suffix is blank
     * @throws BothExistException when something is at {@code to}
     * @throws NotPlainFileException when a copy across volumes finds an entry that is no plain file
     * @throws RestoreFailedException when the originals can neither be removed nor restored
     * @throws IOException when the folder cannot be moved; it is then as it was
     */
    public static Moved move(Path from, Path to, String stagingSuffix, FileOps files) throws IOException {
        Objects.requireNonNull(files, "files");
        if (Objects.requireNonNull(stagingSuffix, "stagingSuffix").isBlank()) {
            // without a suffix the staging folders could not be told from neighbours of the new place
            throw new IllegalArgumentException("The staging suffix is blank");
        }
        PathGuards.requirePlainDirectories(from, true);
        // the new place and every folder above it are plain folders or missing: no link leads the files elsewhere
        PathGuards.requirePlainDirectories(to, false);
        if (Files.exists(to, LinkOption.NOFOLLOW_LINKS)) {
            throw new BothExistException(from, to);
        }
        Path above = to.toAbsolutePath().getParent();
        if (above != null && !Files.isDirectory(above, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectories(above);
            PathGuards.requirePlainDirectories(above, true);
        }
        try {
            files.rename(from, to);
        } catch (AtomicMoveNotSupportedException otherVolume) {
            copyAndRemove(from, to, stagingSuffix, files);
        }
        return new Moved(from, to, stagingSuffix, files);
    }

    private static void copyAndRemove(Path from, Path to, String stagingSuffix, FileOps files) throws IOException {
        Path above = Objects.requireNonNull(to.toAbsolutePath().getParent(), "the folder of the new place");
        String prefix = to.getFileName() + stagingSuffix;
        // what an interrupted run left: a part of a copy, the originals of which are all still in place
        removeStaging(above, prefix);
        List<Path> originals = plainFiles(from);
        long needed = 0;
        for (Path original : originals) {
            needed += Files.size(original);
        }
        FreeSpace.require(above, needed, files::usableSpace);
        // private to its owner from its first moment, so no file is ever in a folder that others may read
        Path staging = files.staging(above, prefix);
        try {
            protectLike(from, staging);
            for (Path original : originals) {
                copyVerified(original, staging.resolve(original.getFileName()), files);
            }
            files.rename(staging, to);
        } catch (IOException | RuntimeException failure) {
            try {
                FolderRemoval.remove(staging);
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        try {
            for (Path original : originals) {
                files.delete(original);
            }
            files.delete(from);
        } catch (IOException | RuntimeException failure) {
            try {
                for (Path copy : plainFiles(to)) {
                    Path original = from.resolve(copy.getFileName());
                    if (!Files.exists(original, LinkOption.NOFOLLOW_LINKS)) {
                        copyVerified(copy, original, files);
                    }
                }
                FolderRemoval.remove(to);
            } catch (IOException | RuntimeException restore) {
                failure.addSuppressed(restore);
                throw new RestoreFailedException(from, to, failure);
            }
            throw failure;
        }
    }

    private static void removeStaging(Path above, String prefix) throws IOException {
        List<Path> left = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(above, entry -> String.valueOf(entry.getFileName()).startsWith(prefix))) {
            entries.forEach(left::add);
        }
        for (Path staging : left) {
            FolderRemoval.remove(staging);
        }
    }

    private static List<Path> plainFiles(Path folder) throws IOException {
        List<Path> found = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path entry : entries) {
                if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    throw new NotPlainFileException(entry);
                }
                found.add(entry);
            }
        }
        return found;
    }

    private static void copyVerified(Path source, Path target, FileOps files) throws IOException {
        files.copy(source, target);
        protectLike(source, target);
        if (Files.mismatch(source, target) != -1L) {
            throw new FileSystemException(source.toString(), target.toString(), "the copy differs from the original");
        }
    }

    /** The owner, group and mode, or the access list, of {@code source}; nothing where the volume has neither. */
    private static void protectLike(Path source, Path target) throws IOException {
        FileKind kind = FileKind.of(source).orElse(null);
        if (kind == FileKind.POSIX) {
            PosixAccess.restore(target, PosixAccess.read(source));
        } else if (kind == FileKind.ACL) {
            AclAccess.set(target, AclAccess.read(source));
        }
    }
}
