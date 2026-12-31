// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Opens a file of the test's own to an account that is not the user, with no administrator right: the read bit of the others, or an allow entry for an account that the access list of
 * the root of the file's drive names (a well-known group, taken from the list and not by a name, which is spelled by the system's language).
 */
public final class ForeignAccess {
    private ForeignAccess() {
    }
    /**
     * Grants read access on {@code path} to an account other than its owner using POSIX permissions or an NTFS access list entry.
     *
     * @param path the file or directory to open to another account
     * @throws IOException if file permissions or access lists cannot be read or updated
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static void grant(Path path) throws IOException {
        FileStore store = Files.getFileStore(path);
        if (store.supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> bits = Files.getPosixFilePermissions(path);
            bits.add(PosixFilePermission.OTHERS_READ);
            Files.setPosixFilePermissions(path, bits);
            return;
        }
        if (!store.supportsFileAttributeView(AclFileAttributeView.class)) {
            throw new UnsupportedOperationException("The file store supports neither POSIX permissions nor ACL views: " + path);
        }
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
        Path root = path.toAbsolutePath().getRoot();
        if (root == null || !Files.getFileStore(root).supportsFileAttributeView(AclFileAttributeView.class)) {
            throw new UnsupportedOperationException("The root of the path does not support ACL views: " + path);
        }
        AclFileAttributeView rootView = Files.getFileAttributeView(root, AclFileAttributeView.class);
        UserPrincipal user = view.getOwner();
        UserPrincipal other = rootView.getAcl().stream().map(AclEntry::principal)
                .filter(principal -> !principal.equals(user)).findFirst().orElseThrow(() -> new IllegalStateException("The root of the drive names no other account"));
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(other).setPermissions(AclEntryPermission.READ_DATA, AclEntryPermission.READ_ATTRIBUTES).build());
        view.setAcl(entries);
    }

    /**
     * Returns whether anyone other than the owner of {@code path} has access to it.
     *
     * @param path the file or directory to inspect
     * @return {@code true} if another account or group has access
     * @throws IOException if file permissions or access lists cannot be read
     * @throws UnsupportedOperationException if the file store supports neither POSIX permissions nor ACL views
     */
    public static boolean isOpenToOthers(Path path) throws IOException {
        FileStore store = Files.getFileStore(path);
        if (store.supportsFileAttributeView("posix")) {
            return Files.getPosixFilePermissions(path).stream().anyMatch(bit -> !bit.name().startsWith("OWNER_"));
        }
        if (!store.supportsFileAttributeView(AclFileAttributeView.class)) {
            throw new UnsupportedOperationException("The file store supports neither POSIX permissions nor ACL views: " + path);
        }
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
        UserPrincipal owner = view.getOwner();
        return view.getAcl().stream().anyMatch(entry -> entry.type() == AclEntryType.ALLOW && !entry.principal().equals(owner));
    }
}
