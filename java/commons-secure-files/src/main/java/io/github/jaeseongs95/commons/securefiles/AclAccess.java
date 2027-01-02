// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Objects;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullUnmarked;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathGuards;

/**
 * The ACL of a path on a file system with ACLs ({@link FileKind#ACL}): what an installer sets on the folders of a host, and what it
 * reads first so that a failed run can put it back. It is the path itself that is read and changed, never what a symbolic link
 * points at ({@link LinkOption#NOFOLLOW_LINKS}).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AclAccess {

    /**
     * Replaces the whole ACL of {@code path} with {@code acl}, refusing symbolic links and reparse points. A folder whose ACL
     * was written takes nothing from the folders above: a later change of an ACL by any tool would hand their entries down to
     * it otherwise.
     *
     * @param path the folder or file
     * @param acl  the new list
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or writing fails
     */
    public static void set(Path path, List<AclEntry> acl) throws IOException {
        set(path, acl, true);
    }

    /**
     * As {@link #set(Path, List)}; with {@code keepOut} false, a folder goes on taking what the folders above give, as a folder
     * that the operator made somewhere else does.
     *
     * @param path    the folder or file
     * @param acl     the new list
     * @param keepOut whether a folder stops taking entries from above
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or writing fails
     */
    public static void set(Path path, List<AclEntry> acl, boolean keepOut) throws IOException {
        BasicFileAttributes attributes = PathGuards.requireNotLink(path);
        write(requireView(path), path, attributes.isDirectory() && keepOut, acl);
    }

    /**
     * Whether the folder at {@code path} takes nothing from the folders above; false for a file.
     *
     * @param path the folder
     * @return whether nothing is inherited
     * @throws IOException when {@code path} is a link/reparse point or the file system has no ACL view, or reading fails
     */
    public static boolean keepsOutInherited(Path path) throws IOException {
        BasicFileAttributes attributes = PathGuards.requireNotLink(path);
        requireView(path);
        return attributes.isDirectory() && hostKeepsOut(path);
    }

    /**
     * Makes the folder at {@code folder} take nothing from the folders above from now on, and leaves its entries as they are. Only a file system with ACLs hands entries
     * down, so nothing is done where there is none.
     *
     * @param folder the folder
     * @throws java.nio.file.AccessDeniedException when this account may not change the ACL of the folder
     * @throws IOException when {@code folder} is a link or no folder, or writing fails
     */
    public static void keepOutInherited(Path folder) throws IOException {
        PathGuards.requirePlainDirectory(folder);
        keepOutInheritedByTheHost(folder);
    }

    /**
     * The ACL of {@code path} (reading needs only the right to read the ACL).
     *
     * @param path the folder or file
     * @return its entries
     * @throws IOException when {@code path} is a link/reparse point, the file system has no ACL view, or reading fails
     */
    public static List<AclEntry> read(Path path) throws IOException {
        PathGuards.requireNotLink(path);
        return requireView(path).getAcl();
    }

    /**
     * Puts the ACL of {@code path} back as {@link #read} found it; a path whose ACL is as it was is not touched.
     *
     * @param path  the folder or file
     * @param saved the entries it had
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or reading or writing fails
     */
    public static void restore(Path path, List<AclEntry> saved) throws IOException {
        restore(path, saved, true);
    }

    /**
     * As {@link #restore(Path, List)} for a folder of which {@link #keepsOutInherited} said {@code keptOut} at that time.
     *
     * @param path    the folder or file
     * @param saved   the entries it had
     * @param keptOut whether it took nothing from above
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or reading or writing fails
     */
    public static void restore(Path path, List<AclEntry> saved, boolean keptOut) throws IOException {
        BasicFileAttributes attributes = PathGuards.requireNotLink(path);
        AclFileAttributeView view = requireView(path);
        boolean keepOut = attributes.isDirectory() && keptOut;
        if (!Objects.equals(saved, view.getAcl()) || !keepOut && keepsOutInherited(path)) {
            write(view, path, keepOut, saved);
        }
    }

    /**
     * The owner of {@code path} (reading needs the right to read the ACL).
     *
     * @param path the folder or file
     * @return its owner
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or reading fails
     */
    public static UserPrincipal owner(Path path) throws IOException {
        PathGuards.requireNotLink(path);
        return requireView(path).getOwner();
    }

    /**
     * Makes {@code owner} the owner of {@code path}. An elevated administrator can do this for a file whose ACL gives it
     * nothing: the Java runtime enables the restore privilege for the call.
     *
     * @param path  the folder or file
     * @param owner the new owner
     * @throws IOException when {@code path} is a link, the file system has no ACL view, or writing fails
     */
    public static void setOwner(Path path, UserPrincipal owner) throws IOException {
        PathGuards.requireNotLink(path);
        requireView(path).setOwner(owner);
    }

    private static void write(AclFileAttributeView view, Path path, boolean keepOut, List<AclEntry> acl) throws IOException {
        view.setAcl(acl);
        if (keepOut) {
            keepOutInheritedByTheHost(path);
        }
    }

    /**
     * How a protection writes an ACL: the list replaces the one of the path, and a folder takes nothing from the folders above. A
     * file goes on taking what they give, as with {@link #set(Path, List)}.
     *
     * @return the writer of {@link OwnerOnly} that blocks the inheritance of folders
     */
    public static OwnerOnly.AclWriter keepingOutInherited() {
        return new OwnerOnly.AclWriter() {
            @Override
            public void write(Path path, List<AclEntry> entries) throws IOException {
                AclAccess.set(path, entries);
            }

            @Override
            public boolean blocksInheritance() {
                return true;
            }
        };
    }

    /**
     * Marks the ACL of {@code path} as taking nothing from the folders above and keeps the entries it has; the JDK writes an ACL
     * without that mark. Only the file system of the host hands entries down, so a path of another provider is left alone.
     */
    private static void keepOutInheritedByTheHost(Path path) throws IOException {
        if (ofTheHost(path)) {
            PathGuards.requireNotLink(path);
            WindowsPinnedDirectory.keepOutInherited(path.toAbsolutePath());
        }
    }

    /** Whether the ACL of {@code path} carries that mark; false for a path of another provider. */
    private static boolean hostKeepsOut(Path path) throws IOException {
        return ofTheHost(path) && WindowsPinnedDirectory.keepsOutInherited(path.toAbsolutePath());
    }

    /** Whether the Win32 boundary reaches the path. The capability is asked first, so no class of JNA is loaded without ACLs. */
    private static boolean ofTheHost(Path path) {
        return Objects.equals(path.getFileSystem(), FileSystems.getDefault())
                && path.getFileSystem().supportedFileAttributeViews().contains("acl") && WindowsPinnedDirectory.isSupported();
    }

    private static AclFileAttributeView requireView(Path path) throws IOException {
        AclFileAttributeView view = findView(path);
        if (view == null) {
            throw new IOException("the ACL of the path cannot be accessed: the file system has no ACLs");
        }
        return view;
    }

    @NullUnmarked
    private static @Nullable AclFileAttributeView findView(Path path) {
        return Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }
}
