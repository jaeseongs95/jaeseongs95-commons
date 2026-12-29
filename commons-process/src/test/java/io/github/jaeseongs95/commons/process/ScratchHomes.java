// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.List;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.Assumptions;

/**
 * The scratch home of the tool-process tests: a folder under the test's temporary folder. The temporary folder is first made private to its owner by the means its file
 * store has: the permission bits {@code rwx------}, or an access list of the owner alone that its children inherit. The product puts its scratch under the user's home,
 * which is private in the same way.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class ScratchHomes {
    /** The start of the name of the scratch folder the tests give to a run. */
    static final String PREFIX = ".tool-scratch";

    /** Makes {@code temporary} private to its owner and returns a new folder in it; ends the test (assumption) on a file store with neither kind of access. */
    static Path ownerOnly(Path temporary) throws IOException {
        var store = Files.getFileStore(temporary);
        if (store.supportsFileAttributeView("posix")) {
            Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rwx------"));
        } else if (store.supportsFileAttributeView("acl")) {
            var view = Files.getFileAttributeView(temporary, AclFileAttributeView.class);
            var entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(Files.getOwner(temporary)).setPermissions(EnumSet.allOf(AclEntryPermission.class))
                    .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build();
            view.setAcl(List.of(entry));
        } else {
            Assumptions.abort("this file store has neither permission bits nor an access list to make a private scratch home");
        }
        return Files.createDirectory(temporary.resolve("scratch-home"));
    }
}
