// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Account;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Node;

/**
 * The private folder of a program: rwx------ and a refusal of a folder that group or other reach where there are permission bits,
 * the access list of the policy where there are ACLs, a refusal where there is neither.
 */
@VeridgerKind("UNIT")
class PrivateFolderTest {

    /** The account of the process of these tests on a file system in memory: the one a new node belongs to. */
    private static final Account ACCOUNT = new Account("user");
    private static final Account ADMINISTRATORS = new Account("HOST\\Administrators");
    private static final Account SYSTEM = new Account("HOST\\System");

    private static PathProtection protection(UserPrincipal... owners) {
        return new FileProtection.Restricted(new AccessPolicy(new LinkedHashSet<>(List.of(owners)), Set.of(), Set.of()));
    }

    private static List<AclEntry> entries(UserPrincipal owner) {
        return AccessPolicy.ownedBy(owner).entries(true);
    }

    // TODO-CASE POSIX: a missing folder is made rwx------, an existing private one is used as it is, an open one is refused with its mode and not changed
    @Test
    void onPosix() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path made = files.path("/etc/app/update");
            Path open = files.path("/etc/app/open");
            files.add(open, true).permissions = PosixFilePermissions.fromString("rwxr-xr-x");

            PrivateFolder.ensure(made, protection(ACCOUNT));
            assertThat(PosixFilePermissions.toString(Objects.requireNonNull(files.node(made)).permissions)).isEqualTo("rwx------");
            PrivateFolder.ensure(made, protection(ACCOUNT));
            assertThatThrownBy(() -> PrivateFolder.ensure(open, protection(ACCOUNT))).isInstanceOf(ExposedPathException.class)
                    .hasMessageContaining("rwxr-xr-x");
            assertThat(Objects.requireNonNull(files.node(open)).permissionChanges).isZero();
        }
    }

    // TODO-CASE ACL: a missing folder is made with the access list of the policy and an existing one gets it
    @Test
    void onAcl() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Path made = files.path("C:/update");
            Path existing = files.path("C:/existing");
            Node node = files.add(existing, true);
            node.acl.add(FilesFixtures.fullControl(FilesFixtures.OTHER));

            PrivateFolder.ensure(made, protection(ACCOUNT));
            PrivateFolder.ensure(existing, protection(ACCOUNT));

            assertThat(Objects.requireNonNull(files.node(made)).acl).isEqualTo(entries(ACCOUNT));
            assertThat(Objects.requireNonNull(files.node(made)).directory).isTrue();
            assertThat(node.acl).isEqualTo(entries(ACCOUNT));
        }
    }

    // TODO-CASE an existing folder of another account is refused and nothing of it is changed, however closed it is and whatever it allows this account
    @Test
    void aFolderOfAnotherAccountIsRefused() {
        try (InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX);
                InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Path closed = posix.path("/closed");
            Node closedNode = posix.add(closed, true);
            closedNode.owner = FilesFixtures.OTHER;
            closedNode.permissions = PosixFilePermissions.fromString(FileModes.PRIVATE_DIRECTORY);
            Path granted = acl.path("C:/granted");
            Node grantedNode = acl.add(granted, true);
            grantedNode.owner = FilesFixtures.OTHER;
            grantedNode.acl.add(FilesFixtures.fullControl(ACCOUNT));

            for (Path foreign : new Path[] {closed, granted}) {
                assertThatThrownBy(() -> PrivateFolder.ensure(foreign, protection(ACCOUNT)))
                        .isInstanceOf(ExposedPathException.class).hasMessageContaining("an owner that is not allowed");
            }

            assertThat(closedNode.permissionChanges + closedNode.ownerChanges).isZero();
            assertThat(grantedNode.aclChanges + grantedNode.ownerChanges).isZero();
        }
    }

    // TODO-CASE ACL: an existing folder of an administrator of the policy is used, keeps its owner and gets the list of the owner alone
    @Test
    void aFolderOfAnAdministratorOfThePolicyIsUsed() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            PathProtection protection = new FileProtection.Restricted(
                    new AccessPolicy(Set.of(ACCOUNT), Set.of(), Set.of(SYSTEM, ADMINISTRATORS)));
            for (Account owner : new Account[] {SYSTEM, ADMINISTRATORS}) {
                Path folder = files.path("C:/" + owner.name().substring("HOST\\".length()));
                Node node = files.add(folder, true);
                node.owner = owner;

                PrivateFolder.ensure(folder, protection);

                assertThat(node.owner).isEqualTo(owner);
                assertThat(node.acl).isEqualTo(entries(ACCOUNT));
            }
        }
    }

    // TODO-CASE ACL: a folder that stays open to an account the policy does not name is refused; one that the policy names is accepted
    @Test
    void anAclThatGrantsMoreIsRefused() throws IOException {
        Account stranger = new Account("stranger");
        try (InMemoryFileSystem leaky = new InMemoryFileSystem(InMemoryFileSystem.ACL).withPersistentExposure("stranger");
                InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            assertThatThrownBy(() -> PrivateFolder.ensure(leaky.path("/a"), protection(ACCOUNT)))
                    .isInstanceOf(ExposedPathException.class).hasMessageContaining("an ACL that allows stranger");
            PrivateFolder.ensure(leaky.path("/d"), protection(ACCOUNT, stranger));

            Path existing = files.path("/e");
            Node node = files.add(existing, true);
            node.acl.add(FilesFixtures.allow(FilesFixtures.OTHER, AccessPolicy.HARMLESS));
            node.acl.add(FilesFixtures.deny(FilesFixtures.OTHER, AclEntryPermission.WRITE_DATA));
            node.acl.add(FilesFixtures.allow(ACCOUNT, EnumSet.allOf(AclEntryPermission.class)));
            PrivateFolder.ensure(existing, protection(ACCOUNT));
            assertThat(node.acl).isEqualTo(entries(ACCOUNT));
        }
    }

    // TODO-CASE a file system with neither permission bits nor access lists is refused before anything is made
    @Test
    void aFileSystemWithNeitherIsRefused() {
        try (InMemoryFileSystem neither = new InMemoryFileSystem(Set.of("basic"))) {
            assertThatThrownBy(() -> PrivateFolder.ensure(neither.path("/f"), protection(ACCOUNT))).isInstanceOf(IOException.class)
                    .hasMessageContaining("neither POSIX permissions nor ACLs");
            assertThat(neither.nodePaths()).isEmpty();
        }
    }

    // TODO-CASE a reparse point and a regular file are refused on either kind, before anything changes
    @Test
    void aReparsePointOrAFileIsRefused() {
        try (InMemoryFileSystem aclFs = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem posixFs = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            for (InMemoryFileSystem files : new InMemoryFileSystem[] {aclFs, posixFs}) {
                Path junction = files.path("/junction");
                Node junctionNode = files.add(junction, true);
                junctionNode.other = true;
                Path file = files.path("/regular");
                files.add(file, false);

                assertThatThrownBy(() -> PrivateFolder.ensure(junction, protection(ACCOUNT))).isInstanceOf(FileSystemException.class);
                assertThatThrownBy(() -> PrivateFolder.ensure(file, protection(ACCOUNT))).isInstanceOf(FileSystemException.class)
                        .hasMessageContaining("not a directory");
                assertThat(junctionNode.aclChanges + junctionNode.permissionChanges).isZero();
            }
        }
    }

    // TODO-CASE on the host a missing folder is made private to the account of this process
    @Test
    void aMissingFolderOfTheHost(@TempDir Path temp) throws IOException {
        Path folder = temp.resolve("schema-update");
        FileProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(FileSystems.getDefault())));

        PrivateFolder.ensure(folder, protection);

        assertThat(folder).isDirectory();
        assertThat(protection.inspect(folder)).isEmpty();
        if (FilesFixtures.hostKind() == FileKind.POSIX) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder))).isEqualTo(FileModes.PRIVATE_DIRECTORY);
        }
    }

    // TODO-CASE on an ACL host an existing folder gets the access list of the policy and is private afterwards
    @Test
    void anExistingFolderOfAnAclHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs are replaced on a file system with ACLs only");
        Path folder = Files.createDirectory(temp.resolve("schema-update"));
        FileProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(Files.getOwner(folder)));

        PrivateFolder.ensure(folder, protection);

        assertThat(protection.inspect(folder)).isEmpty();
        assertThat(AclAccess.keepsOutInherited(folder)).isTrue();
    }

    // TODO-CASE on a POSIX host an existing folder that group or other can reach is refused with its mode and not changed; a private one passes
    @Test
    void anExistingOpenFolderOfAPosixHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.POSIX, "modes exist on a POSIX file system only");
        Path open = Files.createDirectory(temp.resolve("open"));
        Files.setPosixFilePermissions(open, PosixFilePermissions.fromString("rwxr-xr-x"));
        Path closed = Files.createDirectory(temp.resolve("closed"));
        Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString(FileModes.PRIVATE_DIRECTORY));
        PathProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(Files.getOwner(temp)));

        assertThatThrownBy(() -> PrivateFolder.ensure(open, protection)).isInstanceOf(ExposedPathException.class)
                .satisfies(failure -> assertThat(failure).hasMessageContaining("rwxr-xr-x"));
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(open))).isEqualTo("rwxr-xr-x");
        PrivateFolder.ensure(closed, protection);
    }

    // TODO-CASE a folder that this call made and that another account can still reach is refused and gone again; one that was there is refused and stays
    @Test
    void aNewFolderThatStaysOpenIsGoneAgain() {
        try (InMemoryFileSystem leaky = new InMemoryFileSystem(InMemoryFileSystem.ACL).withPersistentExposure("stranger")) {
            Path existing = leaky.path("/existing");
            leaky.add(existing, true);

            for (Path folder : new Path[] {leaky.path("/new"), existing}) {
                assertThatThrownBy(() -> PrivateFolder.ensure(folder, protection(ACCOUNT))).isInstanceOf(ExposedPathException.class)
                        .hasMessageContaining("stranger");
            }

            assertThat(leaky.nodePaths()).containsExactly("/existing");
        }
    }

    // TODO-CASE a folder that stays open is not deleted through a link that has taken the place of the folder above it
    @Test
    void aNewFolderIsNotDeletedThroughALink() {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node above = files.add(files.path("/above"), true);
            PathProtection whileTheFolderIsSwapped = new FilesFixtures.TestProtection() {
                @Override
                public void settle(Path created) throws IOException {
                    above.link = true;
                    throw new ExposedPathException(created, List.of(new Exposure.EmptyAcl()));
                }
            };

            assertThatThrownBy(() -> PrivateFolder.ensure(files.path("/above/new"), whileTheFolderIsSwapped))
                    .isInstanceOf(ExposedPathException.class)
                    .satisfies(failure -> assertThat(failure.getSuppressed()).singleElement()
                            .isInstanceOf(PathGuards.LinkException.class));

            assertThat(files.nodePaths()).containsExactlyInAnyOrder("/above", "/above/new");
        }
    }

    // TODO-CASE no folder is made, and none that is there is changed, below a link
    @Test
    void nothingIsMadeOrChangedBelowALink() {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            files.add(files.path("/above"), true).link = true;
            files.add(files.path("/above/existing"), true);

            for (String name : List.of("new", "existing")) {
                assertThatThrownBy(() -> PrivateFolder.ensure(files.path("/above/" + name), protection(ACCOUNT)))
                        .isInstanceOf(PathGuards.LinkException.class);
            }

            assertThat(files.nodePaths()).containsExactlyInAnyOrder("/above", "/above/existing");
        }
    }

    // TODO-CASE a folder that this call made is gone again when its ACL cannot be set; one that was there stays
    @Test
    void aNewFolderWhoseAclCannotBeSetIsGoneAgain() {
        try (InMemoryFileSystem closed = new InMemoryFileSystem(InMemoryFileSystem.ACL).withoutView("acl")) {
            Path existing = closed.path("/existing");
            closed.add(existing, true);

            assertThatThrownBy(() -> PrivateFolder.ensure(closed.path("/new"), protection(ACCOUNT))).isInstanceOf(IOException.class)
                    .hasMessageContaining("no ACLs");
            assertThatThrownBy(() -> PrivateFolder.ensure(existing, protection(ACCOUNT))).isInstanceOf(IOException.class);

            assertThat(closed.nodePaths()).containsExactly("/existing");
        }
    }
}
