// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Account;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Node;

/** What the folders above a folder of secrets must be: nobody but the current and the administrative accounts can change them. */
@VeridgerKind("UNIT")
class TrustedAncestorTest {

    private static final Account CURRENT = new Account("PC\\me");
    private static final Account SYSTEM = new Account("SYSTEM");
    private static final Account ADMINISTRATORS = new Account("Administrators");
    private static final Account OTHER = new Account("PC\\other");
    private static final Account USERS = new Account("Users");
    private static final Predicate<java.nio.file.attribute.UserPrincipal> ADMINISTRATIVE = Set.<java.nio.file.attribute.UserPrincipal>of(SYSTEM, ADMINISTRATORS)::contains;

    private static Node folder(InMemoryFileSystem files, Account owner, AclEntry... acl) {
        Node node = files.add(files.path("/home"), true);
        node.owner = owner;
        node.acl.addAll(java.util.List.of(acl));
        return node;
    }

    // TODO-CASE A home owned by the account, the system or the administrators is trusted and one of another ordinary account is not.
    @Test
    void ownersOfAnAncestor() throws IOException {
        for (Account owner : new Account[] {CURRENT, SYSTEM, ADMINISTRATORS}) {
            try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
                folder(files, owner);

                TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE);
            }
        }
        for (Account owner : new Account[] {OTHER, USERS}) {
            try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
                folder(files, owner);

                assertThatThrownBy(() -> TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE))
                        .isInstanceOfSatisfying(ExposedPathException.class,
                                refused -> assertThat(refused.exposures()).containsExactly(new Exposure.NotOwner(owner.name())));
            }
        }
    }

    // TODO-CASE With permission bits only the current account may own a folder above, whatever is administrative.
    @Test
    void withPermissionBitsOnlyTheCurrentAccountOwnsAnAncestor() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Node node = folder(files, CURRENT);
            TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE);
            node.owner = SYSTEM;

            assertThatThrownBy(() -> TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE))
                    .isInstanceOf(ExposedPathException.class).hasMessageContaining("an owner that is not allowed");
        }
    }

    // TODO-CASE The usual access list of a home and entries that only read let nobody else change it.
    @Test
    void theUsualListOfAHomeAndReadersAreAccepted() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node node = folder(files, SYSTEM, allow(SYSTEM, EnumSet.allOf(AclEntryPermission.class)),
                    allow(ADMINISTRATORS, EnumSet.allOf(AclEntryPermission.class)),
                    allow(CURRENT, EnumSet.allOf(AclEntryPermission.class)),
                    allow(OTHER, AccessPolicy.READ_FOLDER), allow(USERS, AccessPolicy.READ_FILE));

            TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE);

            assertThat(node.aclChanges + node.ownerChanges).isZero();
        }
    }

    // TODO-CASE Another account that may add, append, delete, delete a child, change the list or take ownership is refused.
    @Test
    void everyControlRightIsRefused() {
        for (AclEntryPermission right : TrustedAncestor.CONTROL) {
            try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
                folder(files, CURRENT, allow(OTHER, EnumSet.of(AclEntryPermission.READ_DATA, right)));

                assertThatThrownBy(() -> TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE))
                        .isInstanceOfSatisfying(ExposedPathException.class, refused -> assertThat(refused.exposures())
                                .containsExactly(new Exposure.Principal(OTHER.name(), Set.of(right))));
            }
        }
        assertThat(TrustedAncestor.CONTROL).containsExactlyInAnyOrder(AclEntryPermission.WRITE_DATA,
                AclEntryPermission.APPEND_DATA, AclEntryPermission.DELETE, AclEntryPermission.DELETE_CHILD,
                AclEntryPermission.WRITE_ACL, AclEntryPermission.WRITE_OWNER);
    }

    // TODO-CASE An entry that applies only below and a DENY entry grant nothing on the folder itself.
    @Test
    void inheritOnlyAndDenyEntriesAreIgnored() throws IOException {
        AclEntry inheritOnly = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(OTHER)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.INHERIT_ONLY, AclEntryFlag.FILE_INHERIT).build();
        AclEntry deny = AclEntry.newBuilder().setType(AclEntryType.DENY).setPrincipal(OTHER)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            folder(files, CURRENT, inheritOnly, deny);

            TrustedAncestor.require(files.path("/home"), CURRENT, ADMINISTRATIVE);
        }
    }

    // TODO-CASE A link, a junction or another reparse point and a file are not a folder to trust.
    @Test
    void onlyARealFolderIsTrusted() {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Path link = files.path("/link");
            files.add(link, true).link = true;
            Path junction = files.path("/junction");
            files.add(junction, true).other = true;
            Path file = files.path("/file");
            files.add(file, false);

            for (Path refused : new Path[] {link, junction}) {
                assertThatThrownBy(() -> TrustedAncestor.require(refused, CURRENT, ADMINISTRATIVE))
                        .isInstanceOf(PathGuards.LinkException.class);
            }
            assertThatThrownBy(() -> TrustedAncestor.require(file, CURRENT, ADMINISTRATIVE))
                    .isInstanceOf(FileSystemException.class).hasMessageContaining("not a directory");
        }
    }

    private static AclEntry allow(Account who, Set<AclEntryPermission> permissions) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(permissions)
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build();
    }
}
