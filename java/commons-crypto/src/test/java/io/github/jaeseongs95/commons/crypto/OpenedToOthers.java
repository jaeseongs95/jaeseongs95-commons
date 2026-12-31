// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Lets other accounts read a file by the means its file store has: permission bits, or an entry of its access list for another account of this machine ({@link AnotherAccount}, never
 * looked up by a name that a localized system spells differently). A machine that has no other account to give access to ends the test with that assumption.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class OpenedToOthers {
    static void open(Path file) throws IOException {
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
            return;
        }
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        assumeTrue(view != null, "this file store has neither permission bits nor an access list to open to others");
        UserPrincipal other = AnotherAccount.other(file.getParent()).orElse(null);
        assumeTrue(other != null, "every place of this machine belongs to the owner, so there is no other account to give access");
        List<AclEntry> entries = new ArrayList<>(view.getAcl());
        entries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(other).setPermissions(AclEntryPermission.READ_DATA, AclEntryPermission.READ_ATTRIBUTES).build());
        view.setAcl(entries);
    }
}
