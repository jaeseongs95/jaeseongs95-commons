// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The owner, the group and the mode of a path on a volume with permission bits: what an installer gives to folders, and what it reads first so that a failed run can put it back. Every read
 * and change is of the path itself and refuses a symbolic link, so that a link never leads a change to what it points at.
 */
public final class PosixAccess {

    /**
     * The owner, the group and the mode of a path, as {@link PosixAccess#read} found them.
     *
     * @param owner the owner
     * @param group the group
     * @param mode the permission bits
     */
    public record State(UserPrincipal owner, GroupPrincipal group, Set<PosixFilePermission> mode) {

        /**
         * Returns the mode as text, such as {@code rw-r--r--}.
         *
         * @return the mode text
         */
        public String modeText() {
            return PosixFilePermissions.toString(mode);
        }
    }

    private PosixAccess() {
    }

    /**
     * Gives {@code path} {@code mode} and, when they are given, the owner and the group.
     *
     * @param path the path
     * @param mode the mode
     * @param owner the owner, or {@code null} to leave it
     * @param group the group, or {@code null} to leave it
     * @throws FileSystemException when {@code path} is a symbolic link
     * @throws IOException when the file system has no permission bits or the change fails
     */
    public static void give(Path path, String mode, @Nullable UserPrincipal owner, @Nullable GroupPrincipal group) throws IOException {
        PosixFileAttributeView view = requireView(path);
        requirePlain(path, view.readAttributes());
        if (owner != null) {
            view.setOwner(owner);
        }
        if (group != null) {
            view.setGroup(group);
        }
        FileModes.apply(path, mode);
    }

    /**
     * Returns the owner, the group and the mode of {@code path}; nothing is changed.
     *
     * @param path the path
     * @return what the path has
     * @throws FileSystemException when {@code path} is a symbolic link or a special file
     * @throws IOException when it cannot be read
     */
    public static State read(Path path) throws IOException {
        PosixFileAttributes attributes = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        requirePlain(path, attributes);
        return new State(attributes.owner(), attributes.group(), attributes.permissions());
    }

    /**
     * Puts the owner, the group and the mode of {@code path} back as {@link #read} found them; what is as it was is not touched.
     *
     * @param path the path
     * @param saved what to put back
     * @throws FileSystemException when {@code path} is now a symbolic link
     * @throws IOException when the file system has no permission bits or the change fails
     */
    public static void restore(Path path, State saved) throws IOException {
        PosixFileAttributeView view = requireView(path);
        PosixFileAttributes now = view.readAttributes();
        requirePlain(path, now);
        if (!Objects.equals(now.owner(), saved.owner())) {
            view.setOwner(saved.owner());
        }
        if (!Objects.equals(now.group(), saved.group())) {
            view.setGroup(saved.group());
        }
        FileModes.apply(path, saved.mode());
    }

    private static void requirePlain(Path path, PosixFileAttributes attributes) throws FileSystemException {
        if (PathGuards.isLinkOrReparse(attributes)) {
            throw new FileSystemException(path.toString(), null, "symbolic link or reparse point");
        }
    }

    private static PosixFileAttributeView requireView(Path path) throws IOException {
        PosixFileAttributeView view = Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("the owner, group and mode of the path cannot be accessed: the file system has no POSIX permissions");
        }
        return view;
    }
}
