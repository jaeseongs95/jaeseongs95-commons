// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.OTHER;
import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.OWNER;
import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.allow;
import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.fullControl;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Account;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Node;

/** A path that is already there is used only when it is the account's own and no other account can change it. */
@VeridgerKind("UNIT")
class OwnedPathTest {

    private static final Account ADMINISTRATORS = new Account("HOST\\Administrators");
    private static final Account SYSTEM = new Account("HOST\\System");
    private static final WellKnownAccounts HOST = account -> switch (account) {
        case SYSTEM -> SYSTEM.name();
        case ADMINISTRATORS -> ADMINISTRATORS.name();
        default -> throw new IllegalArgumentException("not asked for: " + account);
    };

    private final InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
    private final InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL);

    private static Node owned(InMemoryFileSystem files, Path path, UserPrincipal owner) {
        Node node = files.add(path, true);
        node.owner = owner;
        return node;
    }

    private static void assertRefused(ThrowingCallable check, String reason) {
        assertThatThrownBy(check).isInstanceOf(FileSystemException.class).hasMessageContaining(reason);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0325")
    @ValueSource(strings = {"rwx------", "rwxr-xr-x"})
    void anOwnPathWithAModeIsAccepted(String mode) {
        Path path = posix.path("/state");
        owned(posix, path, OWNER).permissions = PosixFilePermissions.fromString(mode);

        assertThatCode(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0326")
    @ValueSource(strings = {"rwx-w----", "rwx----w-"})
    void aModeThatLetsOthersWriteIsRefused(String mode) {
        Path path = posix.path("/state");
        owned(posix, path, OWNER).permissions = PosixFilePermissions.fromString(mode);

        assertRefused(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST), "another account can change it");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0327")
    void aForeignPathWithAModeIsRefused() {
        Path path = posix.path("/state");
        owned(posix, path, OTHER).permissions = PosixFilePermissions.fromString("rwx------");

        assertRefused(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST), "does not belong to the account");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0328")
    void anOwnPathWithAnAclIsAccepted() {
        Path path = acl.path("/state");
        owned(acl, path, OWNER).acl.addAll(List.of(fullControl(OWNER), fullControl(SYSTEM), fullControl(ADMINISTRATORS),
                allow(OTHER, AccessPolicy.READ_FOLDER)));

        assertThatCode(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST)).doesNotThrowAnyException();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0329")
    void aPathOfTheAdministratorsIsAccepted() {
        Path path = acl.path("/state");
        owned(acl, path, ADMINISTRATORS).acl.add(fullControl(OWNER));

        assertThatCode(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0330")
    @EnumSource(value = AclEntryPermission.class,
            names = {"WRITE_DATA", "APPEND_DATA", "DELETE", "DELETE_CHILD", "WRITE_ACL", "WRITE_OWNER"})
    void anEntryThatLetsAnotherAccountChangeItIsRefused(AclEntryPermission permission) {
        Path path = acl.path("/state");
        owned(acl, path, OWNER).acl.addAll(List.of(fullControl(OWNER), allow(OTHER, EnumSet.of(permission))));

        assertRefused(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST), "another account can change it");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0331")
    void aForeignPathWithAnAclIsRefused() {
        Path path = acl.path("/state");
        owned(acl, path, OTHER).acl.add(fullControl(OWNER));

        assertRefused(() -> OwnedPath.require(path, OWNER.name(), Set.of(), HOST), "does not belong to the account");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0332")
    void withoutAnAccountNothingIsOwn() {
        Path path = posix.path("/state");
        owned(posix, path, OWNER);

        assertRefused(() -> OwnedPath.require(path, null, Set.of(), HOST), "does not belong to the account");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0333")
    void aLinkIsRefusedAndAMissingPathIsMissing() {
        Path link = posix.path("/link");
        owned(posix, link, OWNER).link = true;
        Path junction = acl.path("/junction");
        owned(acl, junction, OWNER).other = true;

        assertThatThrownBy(() -> OwnedPath.require(link, OWNER.name(), Set.of(), HOST)).isInstanceOf(PathGuards.LinkException.class);
        assertThatThrownBy(() -> OwnedPath.require(junction, OWNER.name(), Set.of(), HOST)).isInstanceOf(PathGuards.LinkException.class);
        assertThatThrownBy(() -> OwnedPath.require(posix.path("/absent"), OWNER.name(), Set.of(), HOST)).isInstanceOf(NoSuchFileException.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0334")
    void anAccountThatCountsAsOnesOwnIsAccepted() {
        Path path = acl.path("/state");
        owned(acl, path, OTHER).acl.add(fullControl(OTHER));

        assertThatCode(() -> OwnedPath.require(path, Set.of(OTHER))).doesNotThrowAnyException();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0335")
    void aVolumeWithoutProtectionIsAccepted() {
        InMemoryFileSystem stick = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic"));
        Path madeUp = stick.path("/state");
        owned(stick, madeUp, OTHER);
        InMemoryFileSystem plain = new InMemoryFileSystem(Set.of("basic"));
        Path none = plain.path("/state");
        owned(plain, none, OTHER);

        assertThatCode(() -> OwnedPath.require(madeUp, OWNER.name(), Set.of(), HOST)).doesNotThrowAnyException();
        assertThatCode(() -> OwnedPath.require(none, OWNER.name(), Set.of(), HOST)).doesNotThrowAnyException();
    }
}
