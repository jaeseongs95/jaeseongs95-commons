// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** A real link of the host is never followed: what it points at stays as it was. */
@VeridgerKind("CLI")
class SecureFilesLinkTest {

    private static FileProtection ownerOnly() throws IOException {
        return new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(FileSystems.getDefault()), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
    }

    private static void openToEveryone(Path target) throws IOException {
        if (FilesFixtures.hostKind() == FileKind.ACL) {
            ForeignAccess.grantRead(target);
        } else {
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    private static Object protectionOf(Path target) throws IOException {
        return FilesFixtures.hostKind() == FileKind.ACL
                ? List.of(AclAccess.read(target), Files.getAttribute(target, "dos:readonly", LinkOption.NOFOLLOW_LINKS))
                : PosixFilePermissions.toString(Files.getPosixFilePermissions(target, LinkOption.NOFOLLOW_LINKS));
    }

    private static Path link(Path temp, String name, Path target) throws IOException {
        Path link = temp.resolve(name);
        LinkFixtures.directoryLink(link, target);
        return link;
    }

    private static void assertRefusedAndTargetUnchanged(Path target, ThrowingCallable... changes) throws IOException {
        Object before = protectionOf(target);
        for (ThrowingCallable change : changes) {
            assertThatThrownBy(change).isInstanceOf(FileSystemException.class);
        }
        assertThat(protectionOf(target)).isEqualTo(before);
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0025")
    void theAclAccessRefusesALink(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(FilesFixtures.hostKind() == FileKind.ACL, "ACLs exist on a file system with ACLs only");
        Path target = Files.createDirectory(temp.resolve("real-folder"));
        Path link = link(temp, "linked-folder", target);
        List<AclEntry> before = AclAccess.read(target);

        assertRefusedAndTargetUnchanged(target, () -> AclAccess.read(link),
                () -> AclAccess.set(link, AccessPolicy.ownedBy(Files.getOwner(target), AccessPolicy.OwnerCheck.ONE_OF_OWNERS).entries(true)),
                () -> AclAccess.restore(link, before));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0026")
    void thePrivateFolderRefusesALink(@TempDir Path temp) throws IOException {
        Path target = Files.createDirectory(temp.resolve("real-target"));
        openToEveryone(target);
        Path link = link(temp, "linked-folder", target);
        FileProtection protection = ownerOnly();

        assertRefusedAndTargetUnchanged(target, () -> PrivateFolder.ensure(link, protection));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0027")
    void temporaryPathsInAnOpenFolder(@TempDir Path temp) throws IOException {
        Path open = Files.createDirectory(temp.resolve("open-parent"));
        openToEveryone(open);
        Path link = link(temp, "linked-parent", open);
        FileProtection protection = ownerOnly();

        assertThat(protection.inspect(PrivateTemp.file(open, "temp-", ".tmp"), false)).isEmpty();
        assertThat(protection.inspect(PrivateTemp.directory(open, "temp-dir"), true)).isEmpty();
        try (Stream<Path> listing = Files.list(open)) {
            assertThat(listing).hasSize(2);
        }
        assertRefusedAndTargetUnchanged(open, () -> PrivateTemp.file(link, "bad-", ".tmp"), () -> PrivateTemp.directory(link, "bad-dir"));
        try (Stream<Path> listing = Files.list(open)) {
            assertThat(listing).as("nothing was made through the link").hasSize(2);
        }
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0028")
    void aDefaultTemporaryFolderNamedThroughALink(@TempDir Path temp) throws IOException {
        Path target = Files.createDirectory(temp.resolve("real-tmp"));
        Path linked = link(temp, "linked-tmp", target);

        Path created = PrivateTemp.directoryInDefault(linked, "work-");

        assertThat(created).isEmptyDirectory().hasParent(target.toRealPath());
        assertThat(PrivateTemp.file(created, "out-", ".txt")).isEmptyFile();
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0029")
    void aTemporaryFolderBehindALinkIsRefused(@TempDir Path temp) throws IOException {
        Path target = Files.createDirectory(temp.resolve("real-tmp"));
        Path linked = link(temp, "linked-tmp", target);
        Path created = Files.createDirectory(linked.resolve("child-temp"));

        assertThatThrownBy(() -> PrivateTemp.verifyDefaultParent(created)).isInstanceOf(FileSystemException.class);
        assertThat(target.resolve("child-temp")).isDirectory();
    }
}
