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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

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

    // TODO-CASE select takes the policy of the caller for a volume with modes or ACLs, asked with the kind of the volume, and nothing for a volume with neither
    @Test
    void selectChoosesByTheVolume() throws IOException {
        AtomicInteger asked = new AtomicInteger();
        List<FileKind> kinds = new ArrayList<>();
        AccessPolicy policy = AccessPolicy.ownedBy(FilesFixtures.OWNER);
        FileProtection.PolicyChoice choice = (_, kind) -> {
            asked.incrementAndGet();
            kinds.add(kind);
            return policy;
        };
        try (InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(InMemoryFileSystem.ACL);
                InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(InMemoryFileSystem.POSIX);
                InMemoryFileSystem neither = new InMemoryFileSystem(InMemoryFileSystem.ACL).withStoreViews(Set.of("basic", "dos"))) {
            Path aclFolder = folderIn(acl);
            FileProtection expected = new FileProtection.Restricted(policy);

            assertThat(FileProtection.select(folderIn(posix), choice)).contains(expected);
            assertThat(FileProtection.select(aclFolder, choice)).contains(expected);
            assertThat(FileProtection.select(aclFolder.resolve("not-yet"), choice)).contains(expected);
            assertThat(FileProtection.select(folderIn(neither), choice)).isEmpty();
            assertThat(asked).hasValue(3);
            assertThat(kinds).containsExactly(FileKind.POSIX, FileKind.ACL, FileKind.ACL);
        }
    }

    // TODO-CASE select and the private folder fail on a volume that cannot be read instead of taking the views of the file system
    @Test
    void aVolumeThatCannotBeKnownIsAnError() {
        try (InMemoryFileSystem unreadable = new InMemoryFileSystem(InMemoryFileSystem.POSIX).withStoreViews(Set.of("acl"))
                .withUnreadableStore()) {
            Path folder = folderIn(unreadable);

            assertThatThrownBy(() -> FileProtection.select(folder, (_, _) -> AccessPolicy.ownedBy(FilesFixtures.OWNER)))
                    .isInstanceOf(IOException.class).isNotInstanceOf(NoSuchFileException.class);
        }
    }

    // TODO-CASE Unprotected gives no creation attribute, finds and removes nothing and says that nothing is blocked, whatever the file
    @Test
    void unprotectedLeavesDefaults(@TempDir Path temp) throws IOException {
        FileProtection protection = new FileProtection.Unprotected();
        Path file = Files.createFile(temp.resolve("plain.txt"));

        assertThat(protection.creation(temp, true)).isEmpty();
        assertThat(protection.creation(file, false)).isEmpty();
        assertThat(protection.inspect(file)).isEmpty();
        assertThat(protection.repair(file).inheritanceBlocked()).isFalse();
        assertThat(protection.settleNew(file).removed()).isEmpty();
    }

    // TODO-CASE settling a new path with an access list puts the entries of the policy in it and blocks inheritance; one that stays open is refused
    @Test
    void settlingBlocksInheritance() throws IOException {
        AccessPolicy policy = AccessPolicy.ownedBy(FilesFixtures.OWNER);
        FileProtection protection = new FileProtection.Restricted(policy);
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem leaky = new InMemoryFileSystem(InMemoryFileSystem.ACL).withPersistentExposure("stranger")) {
            Path file = files.path("/file");
            InMemoryFileSystem.Node node = files.add(file, false);
            node.acl.add(FilesFixtures.fullControl(FilesFixtures.OWNER));
            node.owner = FilesFixtures.OTHER;

            assertThat(protection.settleNew(file).inheritanceBlocked()).isTrue();
            assertThat(node.owner).isEqualTo(FilesFixtures.OWNER);
            assertThat(node.acl).isEqualTo(policy.entries(false));

            Path open = leaky.path("/open");
            leaky.add(open, false).owner = FilesFixtures.OWNER;
            assertThatThrownBy(() -> protection.settleNew(open)).isInstanceOf(ExposedPathException.class)
                    .hasMessageContaining("an ACL that allows stranger");
        }
    }

    // TODO-CASE on an ACL host a file made with the owner-only ACL and opened to Everyone is reported, and repaired to private
    @Test
    void aclOnTheHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        FileProtection ownerOnly = new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(temp.getFileSystem())));
        Path folder = Files.createDirectory(temp.resolve("private"), ownerOnly.creation(temp, true));
        Path file = Files.createFile(folder.resolve("secret.txt"), ownerOnly.creation(folder, false));
        ownerOnly.settleNew(file);
        var everyone = WellKnownAccounts.host().principal(temp.getFileSystem(), WellKnownAccount.EVERYONE);
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        List<AclEntry> widened = new ArrayList<>(view.getAcl());
        widened.add(FilesFixtures.allow(everyone, EnumSet.of(AclEntryPermission.READ_DATA)));
        view.setAcl(widened);

        assertThat(ownerOnly.inspect(file))
                .containsExactly(new Exposure.Principal(everyone.getName(), EnumSet.of(AclEntryPermission.READ_DATA)));
        assertThat(ownerOnly.repair(file).inheritanceBlocked()).isTrue();
        assertThat(ownerOnly.inspect(file)).isEmpty();
        assertThat(WindowsPinnedDirectory.keepsOutInherited(file)).isTrue();
    }

    // TODO-CASE on the host the protection chosen for a path that does not exist yet is the one of its volume, and the private temporary paths made there can be made read-only and writable again
    @Test
    void theCallersOnTheHost(@TempDir Path temp) throws IOException {
        Path nested = temp.resolve("a").resolve("b").resolve("leaf.txt");
        FileKind kind = FilesFixtures.hostKind();

        Optional<FileProtection> selected = FileProtection.select(nested,
                (fileSystem, _) -> AccessPolicy.ownedBy(ProcessAccount.principal(fileSystem)));
        Path file = PrivateTemp.file(temp, "vol-", ".tmp");
        FileModes.makeReadOnly(file);
        FileModes.makeWritable(file);

        assertThat(FileModes.creation(nested, FileModes.PRIVATE)).hasSize(kind == FileKind.POSIX ? 1 : 0);
        assertThat(file).isRegularFile();
        assertThat(selected.orElseThrow().inspect(file)).isEmpty();
        assertThat(PrivateTemp.directory(temp, "voldir-")).isDirectory();
    }
}
