// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The local storage of secrets at its trusting level: what it creates is private to its owner from its first instant (checked here by the mode or the access
 * list), and what exists is read as it is, whatever its access or owner and through a link; only a folder where a file is needed, a file where a folder is needed and an empty secret
 * file are refused. A case that needs permission bits runs where the file store of the test folder has them, and a case that needs an access control list where the file store has one and
 * has no permission bits: the file store is asked, not the name of the operating system, so a file system of either kind is judged the same way wherever it is. A link is made by
 * {@link LinkFixtures}, which fails a case on a machine that allows none.
 */
@VeridgerKind("SEC")
class LocalPrivateStorageTest {
    private static final String PROBE = TestStorages.PROBE;

    private static final byte[] SECRET = "s3cret-value-0268".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path folder;

    /** A storage that reads what exists as it is; its access lists name the owner the file system gives to a file this process creates. */
    private LocalPrivateStorage storage;

    @BeforeEach
    void storage() throws IOException {
        storage = TestStorages.trusting(folder.resolve("probe"));
    }

    private Path fileWithSecret(String name) throws IOException {
        Path file = folder.resolve(name);
        storage.writeSecret(file, SECRET, AtomicFiles.Existing.NOTHING);
        return file;
    }

    // ---- creating ----

    @Test
    @VeridgerCase("CF-TC-SEC-0207")
    void aNewFileIsWrittenAndNeverReplaced() throws Exception {
        Path file = folder.resolve("key");
        storage.writeSecret(file, SECRET, AtomicFiles.Existing.NOTHING);
        assertThrows(FileAlreadyExistsException.class, () -> storage.writeSecret(file, new byte[] {1}, AtomicFiles.Existing.NOTHING));
        assertArrayEquals(SECRET, Files.readAllBytes(file), "an existing file is not replaced");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0208")
    void aFolderIsCreatedWithItsParentsAndAFolderThatExistsIsLeftAsItIs() throws Exception {
        Path deep = folder.resolve("state").resolve("service");
        storage.createFolder(deep);
        assertTrue(Files.isDirectory(deep));
        Path inside = deep.resolve("kept");
        Files.writeString(inside, "kept");
        storage.createFolder(deep);
        assertTrue(Files.exists(inside));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0209")
    void aNewFileAndAFolderHaveTheModesOnlyTheOwnerUses() throws Exception {
        assumeTrue(hasPermissionBits(), "needs a file store with permission bits");
        Path file = fileWithSecret("key");
        Path deep = folder.resolve("state").resolve("service");
        storage.createFolder(deep);
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(deep)));
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(deep.getParent())), "a parent that is made is private too");
    }

    /** The access list names the owner that the file system gives to a file this process creates there; nothing is looked up by an account name and nothing is added for the system. */
    @Test
    @VeridgerCase("CF-TC-SEC-0210")
    void aNewFileAndAFolderOfAnAccessListFileStoreGrantOnlyTheOwner() throws Exception {
        assumeTrue(hasAccessListOnly(), "needs a file store with an access list and no permission bits");
        Path file = fileWithSecret("key");
        Path directory = folder.resolve("a-folder");
        storage.createFolder(directory);
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(file, PROBE);
        List<AclEntry> fileEntries = Files.getFileAttributeView(file, AclFileAttributeView.class).getAcl();
        assertEquals(1, fileEntries.size(), "the owner and nothing inherited: " + fileEntries);
        assertEquals(owner, fileEntries.getFirst().principal());
        assertEquals(AclEntryType.ALLOW, fileEntries.getFirst().type());
        List<AclEntry> folderEntries = Files.getFileAttributeView(directory, AclFileAttributeView.class).getAcl();
        assertEquals(1, folderEntries.size(), "the owner and nothing inherited: " + folderEntries);
        assertEquals(owner, folderEntries.getFirst().principal());
        assertEquals(AclEntryType.ALLOW, folderEntries.getFirst().type());
    }

    private boolean hasPermissionBits() throws IOException {
        return Files.getFileStore(folder).supportsFileAttributeView("posix");
    }

    private boolean hasAccessListOnly() throws IOException {
        var store = Files.getFileStore(folder);
        return store.supportsFileAttributeView("acl") && !store.supportsFileAttributeView("posix");
    }

    // ---- reading and checking what exists: the PC is trusted ----

    @Test
    @VeridgerCase("CF-TC-SEC-0211")
    void aSecretFileItCreatedIsRead() throws Exception {
        Path file = fileWithSecret("key");
        SecretValue read = storage.readSecret(file);
        assertArrayEquals(SECRET, read.revealBytes());
        assertFalse(read.toString().contains("s3cret"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0212")
    void aFolderWhereAFileIsNeededAndAFileWhereAFolderIsNeededAreRefused() throws Exception {
        Path directory = folder.resolve("a-folder");
        storage.createFolder(directory);
        Path file = fileWithSecret("a-file");
        SecretStorageException notAFile = assertThrows(SecretStorageException.class, () -> storage.readSecret(directory));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, notAFile.failure());
        assertEquals(directory.toString(), notAFile.path());
        assertFalse(String.valueOf(notAFile.getMessage()).contains("s3cret"));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, assertThrows(SecretStorageException.class, () -> storage.requireSafeFolder(file)).failure());
        storage.requireSafeFolder(directory);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0213")
    void anEmptySecretFileAndAMissingOneAreAnErrorAndNeverAnEmptySecret() throws Exception {
        Path file = folder.resolve("empty");
        Files.createFile(file);
        SecretStorageException empty = assertThrows(SecretStorageException.class, () -> storage.readSecret(file));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, empty.failure(), "an empty secret file is refused with the contract's reason, not an IOException of no shape");
        assertEquals(file.toString(), empty.path(), "the refusal names the path and never the content");
        assertThrows(IOException.class, () -> storage.readSecret(folder.resolve("missing")));
        assertThrows(IOException.class, () -> storage.requireSafeFolder(folder.resolve("missing")));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0214")
    void aFileThatTheGroupAndOthersMayReadIsReadAndAFolderOthersMayUseIsAcceptedAndNothingIsRepaired() throws Exception {
        assumeTrue(hasPermissionBits(), "needs a file store with permission bits");
        Path file = fileWithSecret("key");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
        Path state = folder.resolve("state");
        storage.createFolder(state);
        Files.setPosixFilePermissions(state, PosixFilePermissions.fromString("rwxrwxrwx"));
        storage.requireSafeFolder(state);
        assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        assertEquals("rwxrwxrwx", PosixFilePermissions.toString(Files.getPosixFilePermissions(state)));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0215")
    void aLinkToAFileIsReadAndALinkToAFolderIsAccepted() throws Exception {
        Path target = fileWithSecret("target");
        Path link = folder.resolve("link");
        LinkFixtures.symbolicLink(link, target);
        assertArrayEquals(SECRET, storage.readSecret(link).revealBytes());
        Path targetFolder = folder.resolve("target-folder");
        storage.createFolder(targetFolder);
        Path folderLink = folder.resolve("folder-link");
        LinkFixtures.directoryLink(folderLink, targetFolder);
        storage.requireSafeFolder(folderLink);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0216")
    void aFileAnotherAccountMayReadIsReadAndAFolderAnotherAccountMayWriteIsAccepted() throws Exception {
        assumeTrue(hasAccessListOnly(), "needs a file store with an access list and no permission bits");
        Path file = fileWithSecret("key");
        ForeignAccess.grantRead(file);
        AclFileAttributeView fileAcl = Files.getFileAttributeView(file, AclFileAttributeView.class);
        List<AclEntry> fileEntries = fileAcl.getAcl();
        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
        Path directory = folder.resolve("a-folder");
        storage.createFolder(directory);
        ForeignAccess.grantReadWrite(directory);
        AclFileAttributeView folderAcl = Files.getFileAttributeView(directory, AclFileAttributeView.class);
        List<AclEntry> folderEntries = folderAcl.getAcl();
        storage.requireSafeFolder(directory);
        assertEquals(fileEntries, fileAcl.getAcl(), "nothing is repaired");
        assertEquals(folderEntries, folderAcl.getAcl(), "nothing is repaired");
    }
}
