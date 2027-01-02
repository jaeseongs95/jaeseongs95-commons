// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static java.nio.file.attribute.AclEntryPermission.APPEND_DATA;
import static java.nio.file.attribute.AclEntryPermission.DELETE;
import static java.nio.file.attribute.AclEntryPermission.DELETE_CHILD;
import static java.nio.file.attribute.AclEntryPermission.EXECUTE;
import static java.nio.file.attribute.AclEntryPermission.READ_ACL;
import static java.nio.file.attribute.AclEntryPermission.READ_ATTRIBUTES;
import static java.nio.file.attribute.AclEntryPermission.READ_DATA;
import static java.nio.file.attribute.AclEntryPermission.READ_NAMED_ATTRS;
import static java.nio.file.attribute.AclEntryPermission.SYNCHRONIZE;
import static java.nio.file.attribute.AclEntryPermission.WRITE_ACL;
import static java.nio.file.attribute.AclEntryPermission.WRITE_ATTRIBUTES;
import static java.nio.file.attribute.AclEntryPermission.WRITE_DATA;
import static java.nio.file.attribute.AclEntryPermission.WRITE_NAMED_ATTRS;
import static java.nio.file.attribute.AclEntryPermission.WRITE_OWNER;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** The names, modes and access list entries that installations already carry: they are written out here and not derived. */
@VeridgerKind("UNIT")
class FixedValuesTest {

    private static final Set<AclEntryPermission> EVERY_PERMISSION = Set.of(READ_DATA, WRITE_DATA, APPEND_DATA, READ_NAMED_ATTRS,
            WRITE_NAMED_ATTRS, EXECUTE, DELETE_CHILD, READ_ATTRIBUTES, WRITE_ATTRIBUTES, DELETE, READ_ACL, WRITE_ACL, WRITE_OWNER,
            SYNCHRONIZE);
    private static final Set<AclEntryPermission> FILE_READ = Set.of(READ_DATA, READ_NAMED_ATTRS, READ_ATTRIBUTES, READ_ACL, SYNCHRONIZE);
    private static final Set<AclEntryPermission> FOLDER_READ =
            Set.of(READ_DATA, READ_NAMED_ATTRS, READ_ATTRIBUTES, READ_ACL, SYNCHRONIZE, EXECUTE);

    private static AclEntry allow(UserPrincipal who, Set<AclEntryPermission> permissions, AclEntryFlag... flags) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(permissions).setFlags(flags).build();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0321")
    void theEntriesOfANewPrivatePath() throws IOException {
        AccessPolicy policy = new AccessPolicy(Set.of(FilesFixtures.OWNER),
                new LinkedHashSet<>(List.of(FilesFixtures.OTHER, FilesFixtures.OWNER)), Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        FileProtection protection = new FileProtection.Restricted(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            FileAttribute<?>[] folder = protection.creation(files.path("/folder"), true);
            FileAttribute<?>[] file = protection.creation(files.path("/file"), false);

            assertThat(folder).singleElement().satisfies(attribute -> assertThat(attribute.name()).isEqualTo("acl:acl"));
            assertThat(folder[0].value()).isEqualTo(List.of(
                    allow(FilesFixtures.OWNER, EVERY_PERMISSION, AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT),
                    allow(FilesFixtures.OTHER, FOLDER_READ, AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)));
            assertThat(file[0].value())
                    .isEqualTo(List.of(allow(FilesFixtures.OWNER, EVERY_PERMISSION), allow(FilesFixtures.OTHER, FILE_READ)));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0322")
    void theModesOfANewPrivatePath() throws IOException {
        FileProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(FilesFixtures.OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            assertThat(protection.creation(files.path("/folder"), true)[0].value())
                    .isEqualTo(PosixFilePermissions.fromString("rwx------"));
            assertThat(protection.creation(files.path("/file"), false)[0].value())
                    .isEqualTo(PosixFilePermissions.fromString("rw-------"));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0323")
    void theNameOfATemporaryFile() {
        assertThat(PinnedDirectory.newTemporaryName())
                .matches("\\.\\.pinned-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.tmp");
    }
}
