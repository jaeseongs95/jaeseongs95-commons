// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.OTHER;
import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem.Node;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The ACL of a folder of a host: set, read first and put back when a run fails; the owner is never changed. */
@VeridgerKind("UNIT")
class AclAccessTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0309")
    void setReadRestore() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path folder = files.path("C:/folder");
            Node node = files.add(folder, true);
            List<AclEntry> original = AccessPolicy.ownedBy(OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true);
            Path plain = posix.path("/plain");
            posix.add(plain, false);

            AclAccess.set(folder, original);
            List<AclEntry> saved = AclAccess.read(folder);
            AclAccess.set(folder, AccessPolicy.ownedBy(OTHER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true));
            AclAccess.restore(folder, saved);
            int changes = node.aclChanges;
            AclAccess.restore(folder, saved);

            assertThat(saved).isEqualTo(original);
            assertThat(node.acl).isEqualTo(original);
            assertThat(changes).isEqualTo(3);
            assertThat(node.aclChanges).as("an ACL that is as it was is not set again").isEqualTo(changes);
            assertThat(node.ownerChanges).isZero();
            assertThatThrownBy(() -> AclAccess.read(plain)).isInstanceOf(IOException.class).hasMessageContaining("no ACLs");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0310")
    void onAnAclHost(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        Path folder = Files.createDirectory(temp.resolve("folder"));
        List<AclEntry> before = AclAccess.read(folder);
        UserPrincipal owner = Files.getOwner(folder);

        AclAccess.set(folder, AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true));
        assertThat(new FileProtection.Restricted(AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING).inspect(folder, true)).isEmpty();
        assertThat(AclAccess.read(folder)).isNotEmpty().allSatisfy(entry -> assertThat(entry.principal()).isEqualTo(owner));
        AclAccess.restore(folder, before);
        assertThat(AclAccess.read(folder)).isEqualTo(before);
        AclAccess.restore(folder, before);
        assertThat(AclAccess.read(folder)).isEqualTo(before);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0311")
    void inheritanceOnAnyHost(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("folder"));
        Path file = Files.createFile(temp.resolve("file"));
        OwnerOnly.AclWriter writer = AclAccess.keepingOutInherited();

        assertThat(writer.blocksInheritance()).isTrue();
        if (FilesFixtures.hostKind() == FileKind.ACL) {
            writer.write(folder, AclAccess.read(folder));
            writer.write(file, AclAccess.read(file));

            assertThat(AclAccess.keepsOutInherited(folder)).isTrue();
            assertThat(WindowsPinnedDirectory.keepsOutInherited(file)).as("a file goes on inheriting").isFalse();
        } else {
            assertThatThrownBy(() -> writer.write(folder, List.of())).isInstanceOf(IOException.class).hasMessageContaining("no ACLs");
            assertThatThrownBy(() -> AclAccess.keepsOutInherited(folder)).isInstanceOf(IOException.class)
                    .hasMessageContaining("no ACLs");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0312")
    void inheritanceRefusesALink(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("folder"));
        Path link = temp.resolve("link");
        LinkFixtures.directoryLink(link, folder);

        assertThatThrownBy(() -> AclAccess.keepingOutInherited().write(link, List.of())).isInstanceOf(PathGuards.LinkException.class);
        assertThatThrownBy(() -> AclAccess.keepsOutInherited(link)).isInstanceOf(PathGuards.LinkException.class);
    }

    // TODO-CASE keeping the entries of the folders above out changes no entry
    @Test
    void keepingTheFoldersAboveOutChangesNoEntry(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("folder"));
        if (FilesFixtures.hostKind() == FileKind.ACL) {
            List<AclEntry> before = AclAccess.read(folder);

            AclAccess.keepOutInherited(folder);

            assertThat(AclAccess.keepsOutInherited(folder)).isTrue();
            assertThat(AclAccess.read(folder)).isEqualTo(before);
        } else {
            Set<PosixFilePermission> before = Files.getPosixFilePermissions(folder);

            AclAccess.keepOutInherited(folder);

            assertThat(Files.getPosixFilePermissions(folder)).isEqualTo(before);
        }
    }

    // TODO-CASE keeping the folders above out refuses a link and a file, and leaves a file system of another provider alone
    @Test
    void keepingTheFoldersAboveOutTakesAPlainFolderOnly(@TempDir Path temp) throws IOException {
        Path folder = Files.createDirectory(temp.resolve("folder"));
        Path file = Files.createFile(temp.resolve("file"));
        Path link = temp.resolve("link");
        LinkFixtures.directoryLink(link, folder);

        assertThatThrownBy(() -> AclAccess.keepOutInherited(link)).isInstanceOf(PathGuards.LinkException.class);
        assertThatThrownBy(() -> AclAccess.keepOutInherited(file)).isInstanceOf(IOException.class);
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Node node = files.add(files.path("C:/folder"), true);

            AclAccess.keepOutInherited(files.path("C:/folder"));

            assertThat(node.aclChanges + node.ownerChanges).isZero();
        }
    }

    // TODO-CASE a grant typed by hand above a closed folder reaches neither it nor what is closed below it, also after its access was put back
    @Test
    void aGrantByHandOpensNothingElse(@TempDir Path temp) throws IOException, InterruptedException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        UserPrincipal self = Files.getOwner(temp);
        UserPrincipal users = account(temp, WellKnownAccount.USERS);
        UserPrincipal service = account(temp, WellKnownAccount.SERVICE);
        UserPrincipal everyone = account(temp, WellKnownAccount.EVERYONE);
        List<AclEntry> closed = List.of(handedDown(self));
        Path above = Files.createDirectory(temp.resolve("above"));
        AclAccess.set(above, List.of(handedDown(self), handedDown(users)));
        Path home = Files.createDirectory(above.resolve("home"));
        AclAccess.set(home, closed);
        Path lib = Files.createDirectory(home.resolve("lib"));
        AclAccess.set(lib, List.of(handedDown(self), handedDown(service)));
        Path secrets = Files.createDirectory(lib.resolve("secrets"));
        AclAccess.set(secrets, closed);
        AclSnapshot.Saved saved = AclSnapshot.read(lib);
        AclAccess.set(lib, closed);
        AclSnapshot.putBack(List.of(saved), _ -> self);

        grantByHand(home);
        grantByHand(lib);

        assertThat(principals(home)).containsExactlyInAnyOrder(self, everyone);
        assertThat(principals(lib)).containsExactlyInAnyOrder(self, service, everyone);
        assertThat(principals(secrets)).containsExactly(self);
    }

    // TODO-CASE an entry that the folder above hands down too stays when a folder is closed
    @Test
    void theEntriesThatTheFolderAboveAlsoHasStay(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        UserPrincipal self = Files.getOwner(temp);
        Path above = Files.createDirectory(temp.resolve("above"));
        AclAccess.set(above, List.of(handedDown(self)));
        Path home = Files.createDirectory(above.resolve("home"));

        AclAccess.set(home, List.of(handedDown(self)));

        assertThat(principals(home)).containsExactly(self);
    }

    // TODO-CASE an owner that writes an ACL which leaves it no entry still closes the folder to the folders above
    @Test
    void theOwnerClosesAFolderThatLeavesItNoEntry(@TempDir Path temp) throws IOException, InterruptedException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        UserPrincipal self = Files.getOwner(temp);
        Path home = Files.createDirectory(temp.resolve("home"));
        AclAccess.set(home, List.of(handedDown(self)));
        Path keys = Files.createDirectory(home.resolve("keys"));
        List<AclEntry> forTheService = List.of(handedDown(account(temp, WellKnownAccount.SERVICE)));

        AclAccess.set(keys, forTheService);
        try {
            grantByHand(home);

            assertThat(AclAccess.read(keys)).isEqualTo(forTheService);
        } finally {
            // so that the folder of the test can be removed
            AclAccess.set(keys, List.of(handedDown(self)));
        }
    }

    private static AclEntry handedDown(UserPrincipal who) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(who).setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build();
    }

    private static UserPrincipal account(Path on, WellKnownAccount account) throws IOException {
        return WellKnownAccounts.host().principal(on.getFileSystem(), account);
    }

    private static List<UserPrincipal> principals(Path path) throws IOException {
        return AclAccess.read(path).stream().map(AclEntry::principal).toList();
    }

    /** What an administrator types to open a folder and what is below it to everybody. */
    private static void grantByHand(Path folder) throws IOException, InterruptedException {
        String icacls = Path.of(Objects.requireNonNull(System.getenv("SystemRoot")), "System32", "icacls.exe").toString();
        Process process = new ProcessBuilder(icacls, folder.toString(), "/grant", "*S-1-1-0:(OI)(CI)(RX)")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start();
        assertThat(process.waitFor()).isZero();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0313")
    void onAHostWithoutAcls(@TempDir Path temp) {
        Assumptions.assumeTrue(FilesFixtures.hostKind() != FileKind.ACL, "this host has ACLs");

        assertThatThrownBy(() -> AclAccess.read(temp)).isInstanceOf(IOException.class).hasMessageContaining("no ACLs");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0314")
    void aReparsePointAndAMissingViewAreRefused() {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.ACL);
                InMemoryFileSystem noAclView = new InMemoryFileSystem(InMemoryFileSystem.ACL).withoutView("acl")) {
            List<AclEntry> entries = AccessPolicy.ownedBy(FilesFixtures.OWNER, AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true);
            Path junction = files.path("C:/junction");
            InMemoryFileSystem.Node node = files.add(junction, true);
            node.other = true;
            Path plain = noAclView.path("C:/plain");
            noAclView.add(plain, true);

            assertThatThrownBy(() -> AclAccess.read(junction)).isInstanceOf(FileSystemException.class);
            assertThatThrownBy(() -> AclAccess.set(junction, entries)).isInstanceOf(FileSystemException.class);
            assertThatThrownBy(() -> AclAccess.restore(junction, entries)).isInstanceOf(FileSystemException.class);
            assertThat(node.aclChanges + node.ownerChanges).isZero();
            assertThatThrownBy(() -> AclAccess.set(plain, entries)).isInstanceOf(IOException.class).hasMessageContaining("no ACLs");
            assertThatThrownBy(() -> AclAccess.read(plain)).isInstanceOf(IOException.class).hasMessageContaining("no ACLs");
            assertThatThrownBy(() -> AclAccess.restore(plain, entries)).isInstanceOf(IOException.class).hasMessageContaining("no ACLs");
        }
    }
}
