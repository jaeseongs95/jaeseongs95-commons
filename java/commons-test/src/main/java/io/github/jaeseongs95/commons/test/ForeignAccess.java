// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import io.github.jaeseongs95.commons.securefiles.WellKnownAccount;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccounts;

/**
 * Opens a file or folder of the test's own to accounts that are not the user, with no administrator right, and says who can reach one. Where the file store keeps access lists, the
 * account is the well-known group of everyone, found by its security identifier (its name is spelled by the system's language; see {@link WellKnownAccounts}); where it keeps
 * permission bits, the group or the others get the bits.
 *
 * <p>The questions look at the entry itself and never follow a link: a link that took the place of a private file is not reported as that file.
 */
public final class ForeignAccess {
    private static final Set<AclEntryPermission> READ = Set.of(AclEntryPermission.READ_DATA, AclEntryPermission.READ_NAMED_ATTRS, AclEntryPermission.READ_ATTRIBUTES,
            AclEntryPermission.READ_ACL, AclEntryPermission.SYNCHRONIZE);

    private ForeignAccess() {
    }

    /**
     * Lets other accounts read {@code path}, and nothing more: the read bit of the others, or an entry that allows everyone to read.
     *
     * @param path the file or directory to open to other accounts
     * @throws IOException if file permissions or access lists cannot be read or updated, or the group of everyone cannot be looked up
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static void grantRead(Path path) throws IOException {
        FileStore store = Files.getFileStore(path);
        if (store.supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> bits = new HashSet<>(Files.getPosixFilePermissions(path));
            bits.add(PosixFilePermission.OTHERS_READ);
            Files.setPosixFilePermissions(path, bits);
            return;
        }
        allowEveryone(aclView(store, path), path, EnumSet.copyOf(READ), EnumSet.noneOf(AclEntryFlag.class));
    }

    /**
     * Lets other accounts read and write (and for a folder enter) {@code path}; what is made in the folder afterwards gets the same on a file store with access lists.
     *
     * @param path the file or directory to open to other accounts
     * @throws IOException if file permissions or access lists cannot be read or updated, or the group of everyone cannot be looked up
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static void grantReadWrite(Path path) throws IOException {
        FileStore store = Files.getFileStore(path);
        boolean directory = Files.isDirectory(path);
        if (store.supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> bits = new HashSet<>(Files.getPosixFilePermissions(path));
            bits.addAll(PosixFilePermissions.fromString(directory ? "rwxrwxrwx" : "rw-rw-rw-"));
            Files.setPosixFilePermissions(path, bits);
            return;
        }
        Set<AclEntryPermission> rights = EnumSet.copyOf(READ);
        rights.add(AclEntryPermission.WRITE_DATA);
        rights.add(AclEntryPermission.EXECUTE);
        allowEveryone(aclView(store, path), path, rights,
                directory ? EnumSet.of(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT) : EnumSet.noneOf(AclEntryFlag.class));
    }

    /**
     * Whether the file store of {@code path} says who may reach a file at all, by permission bits or by access lists. The other methods need this.
     *
     * @param path an existing file or directory, or a link
     * @return {@code true} if the store supports the {@code posix} or the {@code acl} view
     * @throws IOException if the file store cannot be read
     */
    public static boolean supported(Path path) throws IOException {
        FileStore store = store(path);
        return store.supportsFileAttributeView("posix") || store.supportsFileAttributeView(AclFileAttributeView.class);
    }

    /**
     * Returns whether anyone other than the owner of {@code path} has access to it.
     *
     * @param path the file or directory to inspect, not followed when it is a link
     * @return {@code true} if another account or group has access
     * @throws IOException if file permissions or access lists cannot be read
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static boolean isOpenToOthers(Path path) throws IOException {
        return isOpenToOthers(path, List.of());
    }

    /**
     * {@link #isOpenToOthers(Path)} where the accounts of {@code allowed} do not count (on a file store with access lists; permission bits name no accounts).
     *
     * @param path the file or directory to inspect, not followed when it is a link
     * @param allowed accounts besides the owner whose access is expected, such as the administrators
     * @return {@code true} if an account that is neither the owner nor allowed has access
     * @throws IOException if file permissions or access lists cannot be read
     */
    public static boolean isOpenToOthers(Path path, Collection<UserPrincipal> allowed) throws IOException {
        FileStore store = store(path);
        if (store.supportsFileAttributeView("posix")) {
            return Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS).stream().anyMatch(bit -> !bit.name().startsWith("OWNER_"));
        }
        AclFileAttributeView view = aclView(store, path);
        UserPrincipal owner = view.getOwner();
        return view.getAcl().stream().anyMatch(entry -> entry.type() == AclEntryType.ALLOW && !entry.principal().equals(owner) && !allowed.contains(entry.principal()));
    }

    /**
     * Whether {@code path} belongs to the account that owns it alone: {@link #isLimitedTo} with the owner and no readers.
     *
     * @param path the file or directory to inspect, not followed when it is a link
     * @return {@code true} if only the owner has access
     * @throws IOException if file permissions or access lists cannot be read
     */
    public static boolean isOwnerOnly(Path path) throws IOException {
        return isLimitedTo(path, Files.getOwner(path, LinkOption.NOFOLLOW_LINKS), List.of());
    }

    /**
     * Whether nobody but {@code full} and {@code readers} can reach {@code path}. With access lists: one or more entries that all allow, each for {@code full} (any rights) or for a
     * reader with no more than the rights to read (and, for a folder, to enter). {@code full} is the account the test means, such as that of the process, and need not be the owner
     * of the file. Permission bits name no accounts, so with them this is true when the bits are those of the owner only, whoever {@code full} is.
     *
     * @param path the file or directory to inspect, not followed when it is a link
     * @param full the account that may have any right
     * @param readers accounts that may read and nothing more
     * @return {@code true} if nobody else has access, and the readers only read
     * @throws IOException if file permissions or access lists cannot be read
     */
    public static boolean isLimitedTo(Path path, UserPrincipal full, Collection<UserPrincipal> readers) throws IOException {
        FileStore store = store(path);
        if (store.supportsFileAttributeView("posix")) {
            return Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS).stream().allMatch(bit -> bit.name().startsWith("OWNER_"));
        }
        AclFileAttributeView view = aclView(store, path);
        Set<AclEntryPermission> readable = EnumSet.copyOf(READ);
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            readable.add(AclEntryPermission.EXECUTE);
        }
        List<AclEntry> entries = view.getAcl();
        return !entries.isEmpty() && entries.stream().allMatch(entry -> entry.type() == AclEntryType.ALLOW
                && (entry.principal().equals(full) || readers.contains(entry.principal()) && readable.containsAll(entry.permissions())));
    }

    private static void allowEveryone(AclFileAttributeView view, Path path, Set<AclEntryPermission> rights, Set<AclEntryFlag> flags) throws IOException {
        UserPrincipal everyone = WellKnownAccounts.host().principal(path.getFileSystem(), WellKnownAccount.EVERYONE);
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(everyone).setPermissions(rights).setFlags(flags).build());
        view.setAcl(entries);
    }

    /** The store of the entry itself: asking for the store of a link follows it, so a link is answered by its folder, which also holds a link that leads nowhere. */
    private static FileStore store(Path path) throws IOException {
        return Files.getFileStore(Files.isSymbolicLink(path) ? Objects.requireNonNull(path.toAbsolutePath().getParent(), "folder of the link") : path);
    }

    private static AclFileAttributeView aclView(FileStore store, Path path) {
        if (!store.supportsFileAttributeView(AclFileAttributeView.class)) {
            throw new UnsupportedOperationException("The file store supports neither POSIX permissions nor ACL views: " + path);
        }
        return Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
    }
}
