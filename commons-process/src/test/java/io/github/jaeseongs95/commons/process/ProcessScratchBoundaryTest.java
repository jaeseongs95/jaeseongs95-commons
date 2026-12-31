// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.process.VirtualScratch.NamedPrincipal;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class ProcessScratchBoundaryTest {
    @TempDir
    Path temporary;

    private static ProcessScratch open(Path root) throws IOException {
        return ProcessScratch.open(root, ScratchHomes.PREFIX);
    }

    @Test
    void rejectsARootThatIsNotAFolder() throws IOException {
        Path file = Files.writeString(temporary.resolve("not-a-dir"), "x");
        IOException notDir = assertThrows(IOException.class, () -> open(file));
        assertTrue(notDir.getMessage().contains("not a directory"));
    }

    /** The home grants another account everything, for what is made in it as well: the folder and the file of a run name their owner alone. */
    @Test
    void withAccessListsWhatIsMadeForARunIsItsOwnersAloneWhateverTheHomeGrants() throws IOException {
        var store = Files.getFileStore(temporary);
        assumeTrue(store.supportsFileAttributeView("acl") && !store.supportsFileAttributeView("posix"), "needs a file store with an access list and no permission bits");
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(temporary.resolve("any"), ".test-owner-");
        UserPrincipal other = anotherAccountThan(owner);
        Path home = Files.createDirectory(temporary.resolve("home"));
        Files.getFileAttributeView(home, AclFileAttributeView.class).setAcl(List.of(everythingFor(owner), everythingFor(other)));

        ProcessScratch scratch = open(home);
        for (Path made : List.of(scratch.directory(), scratch.file(".tmp"))) {
            List<AclEntry> entries = Files.getFileAttributeView(made, AclFileAttributeView.class).getAcl();
            assertEquals(1, entries.size(), made + " " + entries);
            assertEquals(AclEntryType.ALLOW, entries.getFirst().type());
            assertEquals(owner, entries.getFirst().principal());
            assertEquals(EnumSet.allOf(AclEntryPermission.class), entries.getFirst().permissions());
        }
    }

    private static AclEntry everythingFor(UserPrincipal account) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(account).setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build();
    }

    /** An account of this machine, taken from the access list of the drive's root: the name of a built-in account is another one in each language of the system. */
    private UserPrincipal anotherAccountThan(UserPrincipal owner) throws IOException {
        return Files.getFileAttributeView(temporary.getRoot(), AclFileAttributeView.class).getAcl().stream().map(AclEntry::principal)
                .filter(account -> !account.equals(owner)).findFirst().orElseThrow();
    }

    @Test
    void withPermissionBitsWhatIsMadeForARunIsItsOwnersAloneWhateverTheHomeGrants() throws IOException {
        assumeTrue(Files.getFileStore(temporary).supportsFileAttributeView("posix"), "needs a file store with permission bits");
        Path home = Files.createDirectory(temporary.resolve("home"));
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwxrwxrwx"));
        ProcessScratch scratch = open(home);
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(scratch.directory())));
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(scratch.file(".tmp"))));
    }

    @Test
    void unsupportedFileStoreAndAtomicAttributeFailuresFailClosed() throws IOException {
        Path backing = Files.createDirectory(temporary.resolve("no-views"));
        VirtualScratch unsupportedStore = new VirtualScratch(backing, false, false);
        Path root = unsupportedStore.virtualRoot();
        IOException noViews = assertThrows(IOException.class, () -> open(root));
        assertTrue(noViews.getMessage().contains("cannot be set"));

        Path backing2 = Files.createDirectory(temporary.resolve("atomic-fail-dir"));
        VirtualScratch dirUnsupported = new VirtualScratch(backing2, true, false);
        dirUnsupported.failAtomicCreateDir = true;
        IOException dirAtomic = assertThrows(IOException.class, () -> open(dirUnsupported.virtualRoot()));
        assertTrue(dirAtomic.getMessage().contains("atomically"));

        Path backing3 = Files.createDirectory(temporary.resolve("atomic-fail-file"));
        VirtualScratch fileUnsupported = new VirtualScratch(backing3, true, false);
        fileUnsupported.failAtomicCreateFile = true;
        ProcessScratch scratch = open(fileUnsupported.virtualRoot());
        IOException fileAtomic = assertThrows(IOException.class, () -> scratch.file(".out"));
        assertTrue(fileAtomic.getMessage().contains("atomically"));
        Files.deleteIfExists(backing3.resolve(scratch.directory().getFileName().toString()));
    }

    /**
     * The folders above the scratch belong to the user and are not judged: they belong to another account, a group and everyone may write them without a sticky bit that can be
     * read, and the owner of a new file is given as a group.
     */
    @Test
    void theFoldersAboveTheScratchAreNotJudged() throws IOException {
        VirtualScratch open = new VirtualScratch(temporary, true, false);
        open.ancestorOwner = new NamedPrincipal("stranger");
        open.ancestorPermissions = PosixFilePermissions.fromString("rwxrwxrwx");
        open.unixModeUnsupported = true;
        open.rootOwner = new NamedPrincipal("stranger");
        open.rootPermissions = PosixFilePermissions.fromString("rwxrwxr-x");
        open.probeOwner = (GroupPrincipal) () -> "wheel";
        ProcessScratch scratch = open(open.virtualRoot());
        Path file = scratch.file(".out");
        assertTrue(Files.exists(temporary.resolve(scratch.directory().getFileName().toString()).resolve(file.getFileName().toString())));
    }

    @Test
    void aScratchFolderThatAnotherUserMayReadIsRefusedAndDeleted() throws IOException {
        VirtualScratch leaky = new VirtualScratch(temporary, true, false);
        leaky.createdDirPermissions = PosixFilePermissions.fromString("rwxr-----");
        IOException refused = assertThrows(IOException.class, () -> open(leaky.virtualRoot()));
        assertTrue(refused.getMessage().contains("accessible by another user"), refused.getMessage());
        assertEquals(List.of(), entries(temporary));
    }

    @Test
    void aScratchFileThatAnotherUserMayReadIsRefusedAndDeleted() throws IOException {
        VirtualScratch leaky = new VirtualScratch(temporary, true, false);
        leaky.createdFilePermissions = PosixFilePermissions.fromString("rw----r--");
        ProcessScratch scratch = open(leaky.virtualRoot());
        IOException refused = assertThrows(IOException.class, () -> scratch.file(".out"));
        assertTrue(refused.getMessage().contains("accessible by another user"), refused.getMessage());
        assertEquals(List.of(), entries(temporary.resolve(scratch.directory().getFileName().toString())));
    }

    private static List<Path> entries(Path folder) throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.toList();
        }
    }

    /** The access list of the scratch is the owner's, by the owner the file system gives to a new file; what the folders above grant or who owns them is not judged. */
    @Test
    @VeridgerCase("CF-TC-SEC-0010")
    void aclVirtualFileSystemChecksTheAccessListOfWhatItMakesAndNothingAboveIt() throws IOException {
        UserPrincipal me = new NamedPrincipal("COMPUTER\\me");
        UserPrincipal stranger = new NamedPrincipal("STRANGER\\evil");
        var fullMe = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(me)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
        var strangerDelete = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(stranger)
                .setPermissions(EnumSet.of(AclEntryPermission.DELETE, AclEntryPermission.WRITE_DATA)).build();

        // 1. Folders above owned by another account that may delete and write, an empty list on the root: used, and the scratch is named for the owner the system gave a new file.
        Path b1 = Files.createDirectory(temporary.resolve("virtual-acl-foreign-above"));
        VirtualScratch c1 = new VirtualScratch(b1, false, true);
        c1.rootOwner = stranger;
        c1.ancestorOwner = stranger;
        c1.systemOwner = stranger;
        c1.probeOwner = me;
        c1.aclForRoot = List.of(fullMe, strangerDelete);
        c1.aclForCreated = List.of(fullMe);
        ProcessScratch scratch = open(c1.virtualRoot());
        assertTrue(Files.isDirectory(b1.resolve(scratch.directory().getFileName().toString())));
        Path file = scratch.file(".tmp");
        assertTrue(Files.exists(b1.resolve(scratch.directory().getFileName().toString()).resolve(file.getFileName().toString())));

        // 2. Missing ACL view (null)
        Path b3 = Files.createDirectory(temporary.resolve("virtual-acl-null"));
        VirtualScratch c3 = new VirtualScratch(b3, false, true);
        c3.probeOwner = me;
        c3.returnNullAclView = true;
        IOException nullViewErr = assertThrows(IOException.class, () -> open(c3.virtualRoot()));
        assertTrue(nullViewErr.getMessage().contains("Cannot verify scratch ACL"));
        try (var entries = Files.list(b3)) {
            assertEquals(0, entries.count(), "rejected ACL scratch directory must be cleaned up");
        }

        // 3. Empty ACL list on the created folder does not grant the owner
        Path b4 = Files.createDirectory(temporary.resolve("virtual-acl-empty"));
        VirtualScratch c4 = new VirtualScratch(b4, false, true);
        c4.probeOwner = me;
        c4.aclForCreated = List.of();
        IOException emptyAclErr = assertThrows(IOException.class, () -> open(c4.virtualRoot()));
        assertTrue(emptyAclErr.getMessage().contains("does not grant its owner access"));

        // 4. Created scratch dir ACL does not grant its owner the required permissions (missing DELETE)
        Path b5 = Files.createDirectory(temporary.resolve("virtual-acl-no-self"));
        VirtualScratch c5 = new VirtualScratch(b5, false, true);
        c5.probeOwner = me;
        var limitedMe = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(me)
                .setPermissions(EnumSet.of(AclEntryPermission.READ_DATA)).build();
        c5.aclForCreated = List.of(limitedMe);
        IOException noSelfErr = assertThrows(IOException.class, () -> open(c5.virtualRoot()));
        assertTrue(noSelfErr.getMessage().contains("does not grant its owner access"));
        try (var entries = Files.list(b5)) {
            assertEquals(0, entries.count(), "rejected ACL scratch directory must be cleaned up");
        }

        // 5. An entry of the owner that is only for inheritance gives the folder itself nothing
        Path b6 = Files.createDirectory(temporary.resolve("virtual-acl-inherit-only"));
        VirtualScratch c6 = new VirtualScratch(b6, false, true);
        c6.probeOwner = me;
        var inheritOnlyMe = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(me)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class)).setFlags(AclEntryFlag.INHERIT_ONLY).build();
        c6.aclForCreated = List.of(inheritOnlyMe);
        IOException inheritErr = assertThrows(IOException.class, () -> open(c6.virtualRoot()));
        assertTrue(inheritErr.getMessage().contains("does not grant its owner access"));
        try (var entries = Files.list(b6)) {
            assertEquals(0, entries.count(), "rejected scratch directory must be cleaned up");
        }

        // 6. Mixed ACL on folder (owner + stranger ALLOW) is rejected and cleaned up
        Path b7 = Files.createDirectory(temporary.resolve("virtual-acl-mixed-dir"));
        VirtualScratch c7 = new VirtualScratch(b7, false, true);
        c7.probeOwner = me;
        c7.aclForCreated = List.of(fullMe, strangerDelete);
        IOException mixedDirErr = assertThrows(IOException.class, () -> open(c7.virtualRoot()));
        assertTrue(mixedDirErr.getMessage().contains("accessible by another user"), mixedDirErr.getMessage());
        assertEquals(List.of(), entries(b7), "rejected mixed-ACL scratch directory must be cleaned up");

        // 7. Mixed ACL on file (owner + stranger ALLOW) is rejected and cleaned up
        Path b8 = Files.createDirectory(temporary.resolve("virtual-acl-mixed-file"));
        VirtualScratch c8 = new VirtualScratch(b8, false, true);
        c8.probeOwner = me;
        c8.aclForCreated = List.of(fullMe);
        ProcessScratch fileScratch = open(c8.virtualRoot());
        c8.aclForCreated = List.of(fullMe, strangerDelete);
        IOException mixedFileErr = assertThrows(IOException.class, () -> fileScratch.file(".tmp"));
        assertTrue(mixedFileErr.getMessage().contains("accessible by another user"), mixedFileErr.getMessage());
        assertEquals(List.of(), entries(b8.resolve(fileScratch.directory().getFileName().toString())),
                "rejected mixed-ACL scratch file must be cleaned up");

        // 8. Foreign INHERIT_ONLY ALLOW entry is also rejected
        Path b9 = Files.createDirectory(temporary.resolve("virtual-acl-stranger-inherit"));
        VirtualScratch c9 = new VirtualScratch(b9, false, true);
        c9.probeOwner = me;
        var strangerInheritOnly = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(stranger)
                .setPermissions(EnumSet.of(AclEntryPermission.READ_DATA)).setFlags(AclEntryFlag.INHERIT_ONLY).build();
        c9.aclForCreated = List.of(fullMe, strangerInheritOnly);
        IOException strangerInheritErr = assertThrows(IOException.class, () -> open(c9.virtualRoot()));
        assertTrue(strangerInheritErr.getMessage().contains("accessible by another user"), strangerInheritErr.getMessage());
        assertEquals(List.of(), entries(b9));
    }

    @Test
    void rejectsSymlinkAndReparsePointScratchEntriesAndCleansUp() throws IOException {
        Path backingSymlink = Files.createDirectory(temporary.resolve("symlink-dir"));
        VirtualScratch symlinkDir = new VirtualScratch(backingSymlink, true, false);
        symlinkDir.createdAsSymlink = true;
        IOException symlinkErr = assertThrows(IOException.class, () -> open(symlinkDir.virtualRoot()));
        assertTrue(symlinkErr.getMessage().contains("plain directory"), symlinkErr.getMessage());
        assertEquals(List.of(), entries(backingSymlink));

        Path backingOther = Files.createDirectory(temporary.resolve("reparse-file"));
        VirtualScratch otherFile = new VirtualScratch(backingOther, true, false);
        ProcessScratch scratch = open(otherFile.virtualRoot());
        otherFile.createdAsOther = true;
        IOException otherErr = assertThrows(IOException.class, () -> scratch.file(".out"));
        assertTrue(otherErr.getMessage().contains("plain file"), otherErr.getMessage());
        assertEquals(List.of(), entries(backingOther.resolve(scratch.directory().getFileName().toString())));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0033")
    void rejectsInvalidPrefix() {
        assertThrows(NullPointerException.class, () -> ProcessScratch.open(temporary, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, ""));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, "a/b"));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, "a\\b"));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, "."));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, ".."));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, "a..b"));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, "a:b"));
        assertThrows(IllegalArgumentException.class, () -> ProcessScratch.open(temporary, "a\0b"));
    }
}
