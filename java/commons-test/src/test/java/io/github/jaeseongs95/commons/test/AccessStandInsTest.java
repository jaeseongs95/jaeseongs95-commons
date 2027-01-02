// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Set;

import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.crypto.LocalPrivateStorage;
import io.github.jaeseongs95.commons.crypto.SecretStorageException;
import io.github.jaeseongs95.commons.crypto.SecretStorageFailure;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccount;
import io.github.jaeseongs95.commons.securefiles.WellKnownAccounts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the access fixtures say of a private file and of one that was opened. */
@VeridgerKind("SEC")
class AccessStandInsTest {
    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-SEC-0033")
    void aPrivateFileIsOwnerOnlyAndAnOpenedOneIsNot() throws IOException {
        Path file = work.resolve("private");
        new LocalPrivateStorage(new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(file, ".probe-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING), LocalPrivateStorage.ReadCheck.NONE, 1024, PinnedDirectory::fileKey).writeSecret(file, new byte[] {1}, AtomicFiles.Existing.NOTHING);
        assertTrue(ForeignAccess.isOwnerOnly(file));

        ForeignAccess.grantReadWrite(file);

        assertFalse(ForeignAccess.isOwnerOnly(file));
        assertTrue(ForeignAccess.isOpenToOthers(file));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0034")
    void aFolderThatWasOpenedIsReported() throws IOException {
        Path folder = Files.createDirectory(work.resolve("folder"));

        ForeignAccess.grantReadWrite(folder);

        assertTrue(ForeignAccess.isOpenToOthers(folder));
    }

    // TODO-CASE Opening a file to read gives other accounts no more than reading it.
    @Test
    void aFileOpenedToReadIsNotOpenedToWrite() throws IOException {
        Path file = privateFile("read-only-for-others");
        UserPrincipal owner = Files.getOwner(file);

        ForeignAccess.grantRead(file);

        assertTrue(ForeignAccess.isOpenToOthers(file));
        assertFalse(ForeignAccess.isOwnerOnly(file));
        if (FileSystemFeatures.posix()) {
            Set<PosixFilePermission> bits = Files.getPosixFilePermissions(file);
            assertTrue(bits.contains(PosixFilePermission.OTHERS_READ));
            assertFalse(bits.contains(PosixFilePermission.OTHERS_WRITE) || bits.contains(PosixFilePermission.GROUP_WRITE), bits.toString());
        } else {
            assertTrue(ForeignAccess.isLimitedTo(file, owner, List.of(everyone(file))), "everyone only reads");
        }
    }

    // TODO-CASE A file that an account may write is not limited to readers of that account.
    @Test
    void anAccountThatMayWriteIsNoReader() throws IOException {
        assumeFalse(FileSystemFeatures.posix(), "permission bits name no accounts");
        Path file = privateFile("written-by-others");
        UserPrincipal owner = Files.getOwner(file);
        UserPrincipal everyone = everyone(file);

        ForeignAccess.grantReadWrite(file);

        assertFalse(ForeignAccess.isLimitedTo(file, owner, List.of(everyone)));
    }

    // TODO-CASE The account that may have any right is the one the test names, not whoever owns the file.
    @Test
    void theFullAccountIsTheOneThatIsNamed() throws IOException {
        Path file = privateFile("named");
        assertTrue(ForeignAccess.supported(file));
        assertTrue(ForeignAccess.isLimitedTo(file, Files.getOwner(file), List.of()));
        assumeFalse(FileSystemFeatures.posix(), "permission bits name no accounts");

        assertFalse(ForeignAccess.isLimitedTo(file, everyone(file), List.of()), "the owner is not the account that was named");
    }

    // TODO-CASE A link that took the place of a private folder is not reported as private.
    @Test
    void aLinkIsAnsweredForItselfAndNotForWhatItLeadsTo() throws IOException {
        Path target = work.resolve("private-folder");
        new LocalPrivateStorage(new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(target, ".probe-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING), LocalPrivateStorage.ReadCheck.NONE, 1024, PinnedDirectory::fileKey).createFolder(target);
        assertTrue(ForeignAccess.isOwnerOnly(target), "control: the target is private");
        Path open = Files.createDirectory(work.resolve("open"));
        // What is made in it afterwards, the link, gets the access of everyone where the store keeps access lists; permission bits of a link are open by themselves.
        ForeignAccess.grantReadWrite(open);
        Path link = open.resolve("link");
        LinkFixtures.directoryLink(link, target);

        assertFalse(ForeignAccess.isOwnerOnly(link));
        assertTrue(ForeignAccess.isOpenToOthers(link));
        assertFalse(ForeignAccess.isLimitedTo(link, Files.getOwner(target), List.of()));
        assertTrue(ForeignAccess.isOwnerOnly(target));
    }

    // TODO-CASE The storage stand-in refuses a link where a plain file is to be replaced, as the real storage does, and leaves it.
    @Test
    void theStorageStandInRefusesALinkAsThePlainFileToReplace() throws IOException {
        TestPrivateStorage storage = new TestPrivateStorage();
        Path target = Files.writeString(work.resolve("target"), "kept");
        Path toFile = LinkFixtures.symbolicLink(work.resolve("to-file"), target);
        Path dangling = LinkFixtures.symbolicLink(work.resolve("dangling"), work.resolve("missing"));

        for (Path link : List.of(toFile, dangling)) {
            SecretStorageException refused = assertThrows(SecretStorageException.class,
                    () -> storage.writeSecret(link, new byte[] {1}, AtomicFiles.Existing.PLAIN_FILE), link.toString());

            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, refused.failure());
            assertTrue(Files.isSymbolicLink(link), "the link is left as it was");
        }
        assertEquals("kept", Files.readString(target));
        assertFalse(Files.exists(work.resolve("missing")));
    }

    private Path privateFile(String name) throws IOException {
        Path file = work.resolve(name);
        new LocalPrivateStorage(new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(file, ".probe-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING), LocalPrivateStorage.ReadCheck.NONE, 1024, PinnedDirectory::fileKey).writeSecret(file, new byte[] {1}, AtomicFiles.Existing.NOTHING);
        return file;
    }

    private static UserPrincipal everyone(Path file) throws IOException {
        return WellKnownAccounts.host().principal(file.getFileSystem(), WellKnownAccount.EVERYONE);
    }
}
