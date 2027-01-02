// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static io.github.jaeseongs95.commons.securefiles.FilesFixtures.HOST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.FileKind;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.process.ProcessAccount;
import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/**
 * A temporary file or folder is private to its owner from its first moment: rw------- and rwx------ where there are POSIX
 * permissions, an owner-only ACL settled at once where there are ACLs, and a path that is exposed after all is deleted, not handed out.
 */
@VeridgerKind("UNIT")
class PrivateTempTest {

    /** The protection a private temporary path of this process has on the host. */
    static FileProtection hostProtection() throws IOException {
        return new FileProtection.Restricted(AccessPolicy.ownedBy(ProcessAccount.principal(HOST)));
    }

    // TODO-CASE POSIX: a temporary file is made rw------- and a folder rwx------ from their first moment; a parent that is a link, a reparse point or a file, or that is reached through a link, is refused and nothing is made
    @Test
    void onPosix() throws IOException {
        try (InMemoryFileSystem posix = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            Path parent = posix.path("/parent");
            posix.add(parent, true);
            Path link = posix.path("/link-parent");
            posix.add(link, true).link = true;
            Path other = posix.path("/other-parent");
            posix.add(other, true).other = true;
            Path file = posix.path("/file-parent");
            posix.add(file, false);

            Path behindLink = posix.path("/link-parent/inner");
            posix.add(behindLink, true);

            Path createdFile = PrivateTemp.file(parent, "secret-", ".tmp");
            Path createdDir = PrivateTemp.directory(parent, "work-");

            assertThat(createdFile.toString()).startsWith("/parent/secret-").endsWith(".tmp");
            assertThat(Objects.requireNonNull(posix.node(createdFile)).directory).isFalse();
            assertThat(PosixFilePermissions.toString(Objects.requireNonNull(posix.node(createdFile)).permissions)).isEqualTo(FileModes.PRIVATE);
            assertThat(Objects.requireNonNull(posix.node(createdFile)).permissionChanges).as("made so, not changed afterwards").isZero();
            assertThat(Objects.requireNonNull(posix.node(createdDir)).directory).isTrue();
            assertThat(PosixFilePermissions.toString(Objects.requireNonNull(posix.node(createdDir)).permissions)).isEqualTo(FileModes.PRIVATE_DIRECTORY);
            for (Path refused : new Path[] {link, other, file, behindLink}) {
                assertThatThrownBy(() -> PrivateTemp.file(refused, "a-", ".tmp")).isInstanceOf(FileSystemException.class);
                assertThatThrownBy(() -> PrivateTemp.directory(refused, "a-")).isInstanceOf(FileSystemException.class);
            }
            assertThat(posix.nodePaths()).hasSize(7);
        }
    }

    // TODO-CASE ACL: a temporary file and folder get the owner-only ACL of the account of this process; a link parent is refused; a path that is still exposed after the settlement is deleted and the call fails
    @Test
    void onAcl() throws IOException {
        String processUser = ProcessAccount.name().orElseThrow();
        try (InMemoryFileSystem clean = new InMemoryFileSystem(InMemoryFileSystem.ACL).withUser(processUser);
                InMemoryFileSystem exposed = new InMemoryFileSystem(InMemoryFileSystem.ACL).withUser(processUser)
                        .withPersistentExposure("STRANGER")) {
            Path parent = clean.path("/acl-parent");
            clean.add(parent, true);
            Path link = clean.path("/acl-link");
            clean.add(link, true).link = true;
            Path exposedParent = exposed.path("/exposed-parent");
            exposed.add(exposedParent, true);
            AccessPolicy expected = AccessPolicy.ownedBy(new InMemoryFileSystem.Account(processUser));

            Path createdFile = PrivateTemp.file(parent, "acl-", ".tmp");
            Path createdDir = PrivateTemp.directory(parent, "acl-dir-");

            assertThat(Objects.requireNonNull(clean.node(createdFile)).acl).isEqualTo(expected.entries(false));
            assertThat(Objects.requireNonNull(clean.node(createdDir)).acl).isEqualTo(expected.entries(true));
            assertThat(Objects.requireNonNull(clean.node(createdDir)).directory).isTrue();
            assertThatThrownBy(() -> PrivateTemp.file(link, "bad-", ".tmp")).isInstanceOf(FileSystemException.class);
            assertThatThrownBy(() -> PrivateTemp.directory(link, "bad-")).isInstanceOf(FileSystemException.class);
            assertThatThrownBy(() -> PrivateTemp.file(exposedParent, "leak-", ".tmp")).isInstanceOf(ExposedPathException.class)
                    .hasMessageContaining("an ACL that allows STRANGER");
            assertThatThrownBy(() -> PrivateTemp.directory(exposedParent, "leak-dir-")).isInstanceOf(ExposedPathException.class)
                    .hasMessageContaining("an ACL that allows STRANGER");
            assertThat(exposed.nodePaths()).containsExactly("/exposed-parent");
        }
    }

    // TODO-CASE the check of a new folder of the default temporary folder gives back that folder when its parent and itself are plain folders, and deletes it when it is not a plain folder
    @Test
    void theDefaultParentCheck() throws IOException {
        try (InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX)) {
            files.add(files.path("/tmp"), true);
            Path created = files.path("/tmp/made-1");
            files.add(created, true);
            Path link = files.path("/tmp/made-2");
            files.add(link, true).link = true;

            assertThat(PrivateTemp.verifyDefaultParent(created)).isSameAs(created);
            assertThatThrownBy(() -> PrivateTemp.verifyDefaultParent(link)).isInstanceOf(FileSystemException.class);
            assertThat(files.nodePaths()).containsExactlyInAnyOrder("/tmp", "/tmp/made-1");
        }
    }

    // TODO-CASE the check refuses a path that has no parent folder
    @Test
    void aPathWithoutParentIsRefused() {
        Path withoutParent = Path.of("temp-without-parent");

        assertThatThrownBy(() -> PrivateTemp.verifyDefaultParent(withoutParent)).isInstanceOf(FileSystemException.class)
                .hasMessageContaining("has no parent");
        assertThat(withoutParent).doesNotExist();
    }

    // TODO-CASE on the host a private temporary file is a new empty regular file with the prefix and suffix, private to its owner
    @Test
    void aTemporaryFileOfTheHost(@TempDir Path temp) throws IOException {
        FileProtection protection = hostProtection();
        Path folder = Files.createDirectory(temp.resolve("private"), protection.creation(temp, true));

        Path file = PrivateTemp.file(folder, "private-", ".tmp");

        assertThat(file).isRegularFile().hasParent(folder).isEmptyFile();
        assertThat(file.getFileName().toString()).startsWith("private-").endsWith(".tmp");
        assertThat(protection.inspect(file)).isEmpty();
        if (FilesFixtures.hostKind() == FileKind.POSIX) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo(FileModes.PRIVATE);
        }
    }

    // TODO-CASE two temporary files of one folder are two files: a name is never used twice
    @Test
    void twoTemporaryFilesAreTwoFiles(@TempDir Path temp) throws IOException {
        Path first = PrivateTemp.file(temp, "private-", ".tmp");
        Path second = PrivateTemp.file(temp, "private-", ".tmp");

        assertThat(first).isNotEqualTo(second).exists();
        assertThat(second).exists();
    }

    // TODO-CASE on the host a private temporary folder is a new empty folder in the parent, private to its owner
    @Test
    void aTemporaryFolderOfTheHost(@TempDir Path temp) throws IOException {
        FileProtection protection = hostProtection();
        Path parent = Files.createDirectory(temp.resolve("private"), protection.creation(temp, true));

        Path folder = PrivateTemp.directory(parent, "seed-");

        assertThat(folder).isEmptyDirectory().hasParent(parent);
        assertThat(folder.getFileName().toString()).startsWith("seed-");
        assertThat(protection.inspect(folder)).isEmpty();
        if (FilesFixtures.hostKind() == FileKind.POSIX) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(folder))).isEqualTo(FileModes.PRIVATE_DIRECTORY);
        }
    }

    // TODO-CASE a private temporary folder in the default temporary folder of the host is empty, has the prefix and is private
    @Test
    void aTemporaryFolderInTheDefaultLocation() throws IOException {
        Path folder = PrivateTemp.directory("test-private");
        try {
            assertThat(folder).isEmptyDirectory();
            assertThat(folder.getFileName().toString()).startsWith("test-private");
            assertThat(hostProtection().inspect(folder)).isEmpty();
        } finally {
            Files.deleteIfExists(folder);
        }
    }
}
