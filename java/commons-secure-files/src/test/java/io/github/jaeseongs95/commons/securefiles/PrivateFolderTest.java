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
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.OwnerOnly;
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
        return new FileProtection.Restricted(new AccessPolicy(new LinkedHashSet<>(List.of(owners)), Set.of(), Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
    }

    private static List<AclEntry> entries(UserPrincipal owner) {
        return AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0429")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0430")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0431")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0432")
    void aFolderOfAnAdministratorOfThePolicyIsUsed() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            PathProtection protection = new FileProtection.Restricted(
                    new AccessPolicy(Set.of(ACCOUNT), Set.of(), Set.of(SYSTEM, ADMINISTRATORS), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0433")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0434")
    void aFileSystemWithNeitherIsRefused() {
        try (InMemoryFileSystem neither = new InMemoryFileSystem(Set.of("basic"))) {
            assertThatThrownBy(() -> PrivateFolder.ensure(neither.path("/f"), protection(ACCOUNT))).isInstanceOf(IOException.class)
                    .hasMessageContaining("neither POSIX permissions nor ACLs");
            assertThat(neither.nodePaths()).isEmpty();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0435")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0436")
    void aMissingFolderOfTheHost(@TempDir Path temp) throws IOException {
        Path folder = temp.resolve("schema-update");
        FileProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(FileSystems.getDefault()), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);

        PrivateFolder.ensure(folder, protection);

        assertThat(folder).isDirectory();
        assertThat(protection.inspect(folder, true)).isEmpty();
        if (FilesFixtures.hostKind() == FileKind.POSIX) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder))).isEqualTo(FileModes.PRIVATE_DIRECTORY);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0437")
    void anExistingFolderOfAnAclHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs are replaced on a file system with ACLs only");
        Path folder = Files.createDirectory(temp.resolve("schema-update"));
        FileProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(Files.getOwner(folder), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);

        PrivateFolder.ensure(folder, protection);

        assertThat(protection.inspect(folder, true)).isEmpty();
        assertThat(AclAccess.keepsOutInherited(folder)).isTrue();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0438")
    void anExistingOpenFolderOfAPosixHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.POSIX, "modes exist on a POSIX file system only");
        Path open = Files.createDirectory(temp.resolve("open"));
        Files.setPosixFilePermissions(open, PosixFilePermissions.fromString("rwxr-xr-x"));
        Path closed = Files.createDirectory(temp.resolve("closed"));
        Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString(FileModes.PRIVATE_DIRECTORY));
        PathProtection protection = new FileProtection.Restricted(AccessPolicy.ownedBy(Files.getOwner(temp), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);

        assertThatThrownBy(() -> PrivateFolder.ensure(open, protection)).isInstanceOf(ExposedPathException.class)
                .satisfies(failure -> assertThat(failure).hasMessageContaining("rwxr-xr-x"));
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(open))).isEqualTo("rwxr-xr-x");
        PrivateFolder.ensure(closed, protection);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0439")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0440")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0441")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0442")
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

    // TODO-CASE A new folder is deleted again also when its settlement fails with an unchecked exception or an error.
    @Test
    void aNewFolderIsGoneAgainAfterEveryFailure() {
        for (Throwable failure : List.of(new IllegalStateException("unchecked"), new AssertionError("error"))) {
            try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
                PathProtection failing = new FilesFixtures.TestProtection() {
                    @Override
                    public void settle(Path created) {
                        if (failure instanceof RuntimeException unchecked) {
                            throw unchecked;
                        }
                        throw (Error) failure;
                    }
                };

                assertThatThrownBy(() -> PrivateFolder.ensure(files.path("/new"), failing)).isSameAs(failure);
                assertThat(files.nodePaths()).isEmpty();
            }
        }
    }
}
