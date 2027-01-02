// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.FileAttribute;
import java.util.EnumSet;
import java.util.Set;
import java.util.List;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Account;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathProtection;

/** What the tests of this module share: the accounts of an in-memory file system and the ACL entries the tests build. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class FilesFixtures {

    /** The file system the tests run on: one kind or the other, so a test of the host says which kind it needs. */
    static final FileSystem HOST = FileSystems.getDefault();
    static final Account OWNER = new Account("owner");
    static final Account OTHER = new Account("other");

    static AclEntry allow(UserPrincipal who, Set<AclEntryPermission> permissions) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(permissions).build();
    }

    static AclEntry deny(UserPrincipal who, AclEntryPermission permission) {
        return AclEntry.newBuilder().setType(AclEntryType.DENY).setPrincipal(who).setPermissions(permission).build();
    }

    static AclEntry fullControl(UserPrincipal who) {
        return allow(who, EnumSet.allOf(AclEntryPermission.class));
    }

    /** The kind of the volume of the temporary folder of the host, where the tests of the host make their files. */
    static FileKind hostKind() {
        try {
            return FileKind.of(Path.of(System.getProperty("java.io.tmpdir"))).orElseThrow();
        } catch (IOException unknown) {
            throw new UncheckedIOException(unknown);
        }
    }

    /** A protection of a test: it looks at the new file and asks for nothing at creation, unless it says otherwise. */
    interface TestProtection extends PathProtection {

        void settle(Path file) throws IOException;

        @Override
        default FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
            return new FileAttribute<?>[0];
        }

        @Override
        default Settlement settleNew(Path justMade) throws IOException {
            settle(justMade);
            return new Settlement(List.of(), false);
        }

        @Override
        default Settlement settleNewKeepingOwner(Path justMade) throws IOException {
            return settleNew(justMade);
        }

        @Override
        default List<Exposure> inspect(Path path, boolean directory) {
            throw new UnsupportedOperationException("a new file is only settled");
        }

        @Override
        default Settlement repair(Path path, boolean directory) {
            throw new UnsupportedOperationException("a new file is only settled");
        }

        @Override
        default Settlement enforce(Path path, boolean directory) {
            throw new UnsupportedOperationException("a new file is only settled");
        }
    }
}
