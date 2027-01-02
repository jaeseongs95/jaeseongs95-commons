// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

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
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** The choice of a protection by the volume of a path, and what it does on the host. */
@VeridgerKind("UNIT")
class FileProtectionTest {

    private static Path folderIn(InMemoryFileSystem files) {
        Path folder = files.path("/folder");
        files.add(folder, true);
        return folder;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0315")
    void selectChoosesByTheVolume() throws IOException {
        AtomicInteger asked = new AtomicInteger();
        List<FileKind> kinds = new ArrayList<>();
        AccessPolicy policy = AccessPolicy.ownedBy(FilesFixtures.OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        FileProtection.PolicyChoice choice = (_, kind) -> {
            asked.incrementAndGet();
            kinds.add(kind);
            return policy;
        };
        try (InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(InMemoryFileSystem.ACL);
                InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(InMemoryFileSystem.POSIX);
                InMemoryFileSystem neither = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic", "dos"))) {
            Path aclFolder = folderIn(acl);
            FileProtection expected = new FileProtection.Restricted(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING);

            assertThat(FileProtection.select(folderIn(posix), choice, OwnerOnly.AdministratorEntries.KEEP_EXISTING)).contains(expected);
            assertThat(FileProtection.select(aclFolder, choice, OwnerOnly.AdministratorEntries.KEEP_EXISTING)).contains(expected);
            assertThat(FileProtection.select(aclFolder.resolve("not-yet"), choice, OwnerOnly.AdministratorEntries.KEEP_EXISTING)).contains(expected);
            assertThat(FileProtection.select(folderIn(neither), choice, OwnerOnly.AdministratorEntries.KEEP_EXISTING)).isEmpty();
            assertThat(asked).hasValue(3);
            assertThat(kinds).containsExactly(FileKind.POSIX, FileKind.ACL, FileKind.ACL);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0316")
    void aVolumeThatCannotBeKnownIsAnError() {
        try (InMemoryFileSystem unreadable = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(Set.of("acl"))
                .withUnreadableStore()) {
            Path folder = folderIn(unreadable);

            assertThatThrownBy(() -> FileProtection.select(folder, (_, _) -> AccessPolicy.ownedBy(FilesFixtures.OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING))
                    .isInstanceOf(IOException.class).isNotInstanceOf(NoSuchFileException.class);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0317")
    void unprotectedLeavesDefaults(@TempDir Path temp) throws IOException {
        FileProtection protection = new FileProtection.Unprotected();
        Path file = Files.createFile(temp.resolve("plain.txt"));

        assertThat(protection.creation(temp, true)).isEmpty();
        assertThat(protection.creation(file, false)).isEmpty();
        assertThat(protection.inspect(file, false)).isEmpty();
        assertThat(protection.repair(file, false).inheritanceBlocked()).isFalse();
        assertThat(protection.settleNew(file).removed()).isEmpty();
        assertThat(protection.settleNewKeepingOwner(file).removed()).isEmpty();
        assertThat(protection.inspect(file, true)).containsExactly(new Exposure.WrongKind(true));
        assertThatThrownBy(() -> protection.repair(temp, false)).isInstanceOf(ExposedPathException.class);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0318")
    void settlingBlocksInheritance() throws IOException {
        AccessPolicy policy = AccessPolicy.ownedBy(FilesFixtures.OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        FileProtection protection = new FileProtection.Restricted(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem leaky = new InMemoryFileSystem(InMemoryFileSystem.ACL).withPersistentExposure("stranger")) {
            Path file = files.path("/file");
            InMemoryFileSystem.Node node = files.add(file, false);
            node.acl.add(FilesFixtures.fullControl(FilesFixtures.OWNER));
            node.owner = FilesFixtures.OTHER;

            assertThat(protection.settleNew(file).inheritanceBlocked()).as("a file goes on inheriting").isFalse();
            assertThat(node.owner).isEqualTo(FilesFixtures.OWNER);
            assertThat(node.acl).isEqualTo(policy.entries(false));
            Path folder = files.path("/made");
            files.add(folder, true).acl.add(FilesFixtures.fullControl(FilesFixtures.OTHER));
            Objects.requireNonNull(files.node(folder)).owner = FilesFixtures.OWNER;
            assertThat(protection.settleNew(folder).inheritanceBlocked()).isTrue();

            Path open = leaky.path("/open");
            leaky.add(open, false).owner = FilesFixtures.OWNER;
            assertThatThrownBy(() -> protection.settleNew(open)).isInstanceOf(ExposedPathException.class)
                    .hasMessageContaining("an ACL that allows stranger");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0319")
    void aclOnTheHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        FileProtection ownerOnly = new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(temp.getFileSystem()), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        Path folder = Files.createDirectory(temp.resolve("private"), ownerOnly.creation(temp, true));
        Path file = Files.createFile(folder.resolve("secret.txt"), ownerOnly.creation(folder, false));
        ownerOnly.settleNew(file);
        var everyone = WellKnownAccounts.host().principal(temp.getFileSystem(), WellKnownAccount.EVERYONE);
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        List<AclEntry> widened = new ArrayList<>(view.getAcl());
        widened.add(FilesFixtures.allow(everyone, EnumSet.of(AclEntryPermission.READ_DATA)));
        view.setAcl(widened);

        assertThat(ownerOnly.inspect(file, false))
                .containsExactly(new Exposure.Principal(everyone.getName(), EnumSet.of(AclEntryPermission.READ_DATA)));
        assertThat(ownerOnly.repair(file, false).inheritanceBlocked()).isFalse();
        assertThat(ownerOnly.inspect(file, false)).isEmpty();
        assertThat(WindowsPinnedDirectory.keepsOutInherited(file)).isFalse();
        assertThat(ownerOnly.enforce(folder, true).inheritanceBlocked()).isTrue();
        assertThat(WindowsPinnedDirectory.keepsOutInherited(folder)).isTrue();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0320")
    void theCallersOnTheHost(@TempDir Path temp) throws IOException {
        Path nested = temp.resolve("a").resolve("b").resolve("leaf.txt");
        FileKind kind = FilesFixtures.hostKind();

        Optional<FileProtection> selected = FileProtection.select(nested,
                (fileSystem, _) -> AccessPolicy.ownedBy(ProcessAccount.principal(fileSystem), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        Path file = PrivateTemp.file(temp, "vol-", ".tmp");
        FileModes.makeReadOnly(file);
        FileModes.makeWritable(file);

        assertThat(FileModes.creation(nested, FileModes.PRIVATE)).hasSize(kind == FileKind.POSIX ? 1 : 0);
        assertThat(file).isRegularFile();
        assertThat(selected.orElseThrow().inspect(file, false)).isEmpty();
        assertThat(PrivateTemp.directory(temp, "voldir-")).isDirectory();
    }
}
