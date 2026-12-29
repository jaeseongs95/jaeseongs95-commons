// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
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

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Opens a file of the test's own to an account that is not the user, with no administrator right: the read bit of the others, or an allow entry for an account that the access list of
 * the root of the file's drive names (a well-known group, taken from the list and not by a name, which is spelled by the system's language).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ForeignAccess {
    public static void grant(Path path) throws IOException {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            Set<PosixFilePermission> bits = Files.getPosixFilePermissions(path);
            bits.add(PosixFilePermission.OTHERS_READ);
            Files.setPosixFilePermissions(path, bits);
            return;
        }
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
        UserPrincipal user = view.getOwner();
        UserPrincipal other = Files.getFileAttributeView(path.toAbsolutePath().getRoot(), AclFileAttributeView.class).getAcl().stream().map(AclEntry::principal)
                .filter(principal -> !principal.equals(user)).findFirst().orElseThrow(() -> new IllegalStateException("The root of the drive names no other account"));
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(other).setPermissions(AclEntryPermission.READ_DATA, AclEntryPermission.READ_ATTRIBUTES).build());
        view.setAcl(entries);
    }

    /** Whether anyone but the owner of the path may use it. */
    public static boolean isOpenToOthers(Path path) throws IOException {
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            return Files.getPosixFilePermissions(path).stream().anyMatch(bit -> !bit.name().startsWith("OWNER_"));
        }
        AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
        UserPrincipal owner = view.getOwner();
        return view.getAcl().stream().anyMatch(entry -> entry.type() == AclEntryType.ALLOW && !entry.principal().equals(owner));
    }
}
