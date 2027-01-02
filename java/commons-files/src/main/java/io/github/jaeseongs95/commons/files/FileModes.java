// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * The permission bits of files, and the read-only mark of a finished file, by what the volume of the path offers ({@link FileKind}). Where there are no permission bits a file is left to
 * the protection of the folder it is in. Every change of an existing file refuses a symbolic link, a junction or another reparse point: neither the link nor what it leads to is changed.
 */
public final class FileModes {
    /** A file only its owner can read and write. */
    public static final String PRIVATE = "rw-------";
    /** A folder only its owner can use. */
    public static final String PRIVATE_DIRECTORY = "rwx------";
    /** A file only its owner can read: the form of a file that is finished and never changed again. */
    public static final String PRIVATE_READ_ONLY = "r--------";
    /** A file that its owner and its group can read. */
    public static final String GROUP_READABLE = "rw-r-----";
    /** A file that everybody can read and its owner write. */
    public static final String WORLD_READABLE = "rw-r--r--";
    /** A program that everybody can read and run and its owner write. */
    public static final String WORLD_EXECUTABLE = "rwxr-xr-x";

    private FileModes() {
    }

    /**
     * Returns the attribute that gives a new file or folder {@code mode} from its first moment, so that it never exists with wider permissions; none where the volume has no permission bits.
     *
     * @param path the new file or the folder it is made in
     * @param mode the mode, such as {@code rw-------}
     * @return the attributes to pass to the creating call
     * @throws IOException when the volume cannot be found
     */
    public static FileAttribute<?>[] creation(Path path, String mode) throws IOException {
        return FileKind.of(path).equals(Optional.of(FileKind.POSIX))
                ? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(mode))}
                : new FileAttribute<?>[0];
    }

    /**
     * Gives an existing file {@code mode}; nothing where the volume has no permission bits.
     *
     * @param file the file
     * @param mode the mode, such as {@code rw-r-----}
     * @throws IOException when the file is a link or cannot be changed
     */
    public static void apply(Path file, String mode) throws IOException {
        apply(file, PosixFilePermissions.fromString(mode));
    }

    /**
     * Gives an existing file {@code mode}; nothing where the volume has no permission bits. A symbolic link is refused and never followed to its target.
     *
     * @param file the file
     * @param mode the permission bits
     * @throws IOException when the file is a link or cannot be changed
     */
    public static void apply(Path file, Set<PosixFilePermission> mode) throws IOException {
        if (FileKind.of(file).equals(Optional.of(FileKind.POSIX))) {
            PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view != null) {
                requirePlain(file, view.readAttributes());
                // NOFOLLOW_LINKS is kept so the kernel-level check applies once the JDK passes it on: setMode of OpenJDK 25 gives O_NOFOLLOW to open(2) as the mode, not as a flag.
                view.setPermissions(mode);
            }
        }
    }

    /**
     * Makes a regular file one that cannot be changed: {@link #PRIVATE_READ_ONLY} where there are permission bits, else the read-only flag. Whether a file is closed is told by the
     * caller's own record, never by this mark (a process that runs as root writes anyway).
     *
     * @param file the regular file
     * @throws IOException when the path is a link or no regular file, the volume has neither permission bits nor the DOS flag, or the change fails
     */
    public static void makeReadOnly(Path file) throws IOException {
        requireRegularFile(file);
        if (FileKind.of(file).equals(Optional.of(FileKind.POSIX))) {
            posixView(file).setPermissions(PosixFilePermissions.fromString(PRIVATE_READ_ONLY));
        } else {
            dosView(file).setReadOnly(true);
        }
    }

    /**
     * Makes a regular file one that its owner can write again: where there are permission bits only the owner's write bit is added and the rest stay, else the read-only flag is cleared.
     *
     * @param file the regular file
     * @throws IOException when the path is a link or no regular file, the volume has neither permission bits nor the DOS flag, or the change fails
     */
    public static void makeWritable(Path file) throws IOException {
        requireRegularFile(file);
        if (FileKind.of(file).equals(Optional.of(FileKind.POSIX))) {
            PosixFileAttributeView view = posixView(file);
            Set<PosixFilePermission> mode = EnumSet.noneOf(PosixFilePermission.class);
            mode.addAll(view.readAttributes().permissions());
            mode.add(PosixFilePermission.OWNER_WRITE);
            view.setPermissions(mode);
        } else {
            dosView(file).setReadOnly(false);
        }
    }

    /**
     * Makes a regular file one that only its owner can read and write: {@link #PRIVATE} where there are permission bits, so that no bit of the group or of others stays, else the
     * read-only flag is cleared and who may use the file is left to its access list.
     *
     * @param file the regular file
     * @throws IOException when the path is a link or no regular file, the volume has neither permission bits nor the DOS flag, or the change fails
     */
    public static void makePrivate(Path file) throws IOException {
        requireRegularFile(file);
        if (FileKind.of(file).equals(Optional.of(FileKind.POSIX))) {
            posixView(file).setPermissions(PosixFilePermissions.fromString(PRIVATE));
        } else {
            dosView(file).setReadOnly(false);
        }
    }

    private static PosixFileAttributeView posixView(Path file) throws IOException {
        PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("POSIX file attribute view is unavailable: " + file);
        }
        return view;
    }

    private static DosFileAttributeView dosView(Path file) throws IOException {
        if (!FileKind.hasDosView(file)) {
            throw new IOException("File store supports neither POSIX nor DOS read-only attributes: " + file);
        }
        DosFileAttributeView view = Files.getFileAttributeView(file, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("DOS file attribute view is unavailable: " + file);
        }
        return view;
    }

    private static void requireRegularFile(Path file) throws IOException {
        if (!PathGuards.requireNotLink(file).isRegularFile()) {
            throw new FileSystemException(file.toString(), null, "not a regular file");
        }
    }

    private static void requirePlain(Path file, PosixFileAttributes attributes) throws IOException {
        if (PathGuards.isLinkOrReparse(attributes)) {
            throw new FileSystemException(file.toString(), null, "symbolic link or reparse point");
        }
    }
}
