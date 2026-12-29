// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/**
 * The local storage of secrets. It trusts the PC: what it creates is private to its owner from its first instant (checked here by the mode or the access
 * list), and what exists is read as it is, whatever its access or owner and through a link; only a folder where a file is needed, a file where a folder is needed and an empty secret
 * file are refused. A case that needs permission bits runs where the file store of the test folder has them, and a case that needs an access control list where the file store has one and
 * has no permission bits: the file store is asked, not the name of the operating system, so a file system of either kind is judged the same way wherever it is. A link is made by
 * {@link LinkFixtures}, which ends a case with an explicit assumption on a machine that allows none.
 */
class LocalPrivateStorageTest {
    private static final String PROBE = ".test-owner-";

    private static final byte[] SECRET = "s3cret-value-0268".getBytes(StandardCharsets.UTF_8);

    /** The storage as a product builds it: where an access list is made it names the owner the file system gives to a file this process creates. */
    private final LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);

    @TempDir
    Path folder;

    private Path fileWithSecret(String name) throws IOException {
        Path file = folder.resolve(name);
        storage.createFile(file);
        Files.write(file, SECRET);
        return file;
    }

    // ---- creating ----

    @Test
    void aFileIsCreatedEmptyAndNeverReplaced() throws Exception {
        Path file = folder.resolve("key");
        storage.createFile(file);
        assertEquals(0, Files.size(file));
        Files.write(file, SECRET);
        assertThrows(FileAlreadyExistsException.class, () -> storage.createFile(file));
        assertArrayEquals(SECRET, Files.readAllBytes(file), "an existing file is not replaced");
    }

    @Test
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
    void aSecretFileItCreatedIsRead() throws Exception {
        Path file = fileWithSecret("key");
        SecretValue read = storage.readSecret(file);
        assertArrayEquals(SECRET, read.revealBytes());
        assertFalse(read.toString().contains("s3cret"));
    }

    @Test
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
    void anEmptySecretFileAndAMissingOneAreAnErrorAndNeverAnEmptySecret() throws Exception {
        Path file = folder.resolve("empty");
        storage.createFile(file);
        SecretStorageException empty = assertThrows(SecretStorageException.class, () -> storage.readSecret(file));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, empty.failure(), "an empty secret file is refused with the contract's reason, not an IOException of no shape");
        assertEquals(file.toString(), empty.path(), "the refusal names the path and never the content");
        assertThrows(IOException.class, () -> storage.readSecret(folder.resolve("missing")));
        assertThrows(IOException.class, () -> storage.requireSafeFolder(folder.resolve("missing")));
    }

    @Test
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
    void aFileAnotherAccountMayReadIsReadAndAFolderAnotherAccountMayWriteIsAccepted() throws Exception {
        assumeTrue(hasAccessListOnly(), "needs a file store with an access list and no permission bits");
        Path file = fileWithSecret("key");
        UserPrincipal users = AnotherAccount.other(folder).orElse(null);
        assumeTrue(users != null, "every place of this machine belongs to the owner, so there is no other account to give access");
        AclFileAttributeView fileAcl = Files.getFileAttributeView(file, AclFileAttributeView.class);
        List<AclEntry> fileEntries = new ArrayList<>(fileAcl.getAcl());
        fileEntries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(users)
                .setPermissions(EnumSet.of(AclEntryPermission.READ_DATA, AclEntryPermission.WRITE_DATA)).build());
        fileAcl.setAcl(fileEntries);
        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
        Path directory = folder.resolve("a-folder");
        storage.createFolder(directory);
        AclFileAttributeView folderAcl = Files.getFileAttributeView(directory, AclFileAttributeView.class);
        List<AclEntry> folderEntries = new ArrayList<>(folderAcl.getAcl());
        folderEntries.add(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(users)
                .setPermissions(EnumSet.of(AclEntryPermission.WRITE_DATA, AclEntryPermission.ADD_FILE)).build());
        folderAcl.setAcl(folderEntries);
        storage.requireSafeFolder(directory);
        assertEquals(fileEntries.size(), fileAcl.getAcl().size(), "nothing is repaired");
    }

    @Test
    void lifecycleObjectsCreateAndRevalidateRecordsWithoutReplacingExistingData() throws Exception {
        Path home = folder.resolve("home");
        Files.createDirectory(home);
        Path unrelated = Files.writeString(home.resolve("keep"), "keep me");
        var objects = storage.lifecycleObjects(home, "control", "lock");
        Path directory = home.toRealPath().resolve("control");
        assertEquals(directory.resolve("lock"), objects.file());
        assertEquals(3, objects.identities().length);
        Path launch = directory.resolve("launch-first");
        Object launchIdentity = objects.createLaunchRecord(launch);
        assertEquals(launchIdentity, objects.requireLaunchRecord(launch));
        Files.writeString(launch, "existing launch");
        assertThrows(FileAlreadyExistsException.class, () -> objects.createLaunchRecord(launch));
        assertEquals("existing launch", Files.readString(launch));
        var reopened = storage.lifecycleObjects(home, "control", "lock");
        assertEquals(objects.file(), reopened.file());
        assertEquals("existing launch", Files.readString(launch));
        assertEquals("keep me", Files.readString(unrelated));
    }

    /** Every file here is as private as a record is, so the only thing wrong with it is its name or its folder. */
    @Test
    void aRecordOfAnotherNameOrFolderIsRefusedHoweverPrivateItIs() throws Exception {
        Path home = Files.createDirectory(folder.resolve("home"));
        var objects = storage.lifecycleObjects(home, "control", "lock");
        Path directory = objects.file().getParent();
        Path outsideLaunch = directory.resolveSibling("launch-outside");
        Path wrongName = directory.resolve("other");
        for (Path existing : List.of(outsideLaunch, wrongName)) {
            storage.createFile(existing);
        }
        assertThrows(IOException.class, () -> objects.requireLaunchRecord(outsideLaunch));
        assertThrows(IOException.class, () -> objects.requireLaunchRecord(wrongName));
    }

    @Test
    void aLaunchRecordIsNotMadeUnderAnotherNameOrInAnotherFolder() throws Exception {
        Path home = Files.createDirectory(folder.resolve("home"));
        var objects = storage.lifecycleObjects(home, "control", "lock");
        Path outside = objects.file().resolveSibling("..").normalize().resolve("launch-new");
        Path wrongName = objects.file().resolveSibling("new");
        assertThrows(IOException.class, () -> objects.createLaunchRecord(outside));
        assertThrows(IOException.class, () -> objects.createLaunchRecord(wrongName));
        assertFalse(Files.exists(outside));
        assertFalse(Files.exists(wrongName));
    }

    @Test
    void aRecordThatIsNotThereIsRefused() throws Exception {
        Path home = Files.createDirectory(folder.resolve("home"));
        var objects = storage.lifecycleObjects(home, "control", "lock");
        assertThrows(IOException.class, () -> objects.requireLaunchRecord(objects.file().resolveSibling("launch-missing")));
    }

    /**
     * An installation that is told to stop may be anywhere in the preparation. Each case has a storage of its own: one that already knows the owner of new files makes no probe file,
     * and the case would not show that a probe is cleaned up.
     */
    @TestFactory
    Stream<DynamicTest> aCancellationAtAnyCheckEndsThePreparationAndLeavesTheHomeClean() throws Exception {
        AtomicInteger total = new AtomicInteger();
        new LocalPrivateStorage(PROBE).lifecycleObjects(Files.createDirectory(folder.resolve("reference")), "control", "lock", total::incrementAndGet);
        return IntStream.rangeClosed(1, total.get()).mapToObj(stopAt -> DynamicTest.dynamicTest("check " + stopAt + " of " + total.get(), () -> cancelledAt(stopAt)));
    }

    private void cancelledAt(int stopAt) throws IOException {
        Path home = Files.createDirectory(folder.resolve("cancel-" + stopAt));
        Path keep = Files.writeString(home.resolve("keep"), "untouched");
        AtomicInteger calls = new AtomicInteger();
        IOException cancellation = new IOException("cancelled");
        IOException observed = assertThrows(IOException.class, () -> new LocalPrivateStorage(PROBE).lifecycleObjects(home, "control", "lock", () -> {
            if (calls.incrementAndGet() == stopAt) {
                throw cancellation;
            }
        }));
        assertSame(cancellation, observed, "the caller sees its own cancellation");
        assertEquals("untouched", Files.readString(keep));
        try (var children = Files.list(home)) {
            assertEquals(List.of(), children.map(child -> child.getFileName().toString()).filter(name -> !Set.of("keep", "control").contains(name)).toList(), "nothing temporary is left");
        }
    }

    @Test
    void lifecycleRejectsWrongObjectTypesWithoutReplacingThem() throws Exception {
        Path home = Files.createDirectory(folder.resolve("home"));
        Path control = Files.writeString(home.resolve("control"), "preserve");
        assertThrows(IOException.class, () -> storage.lifecycleObjects(home, "control", "lock"));
        assertEquals("preserve", Files.readString(control));
        Files.delete(control);
        storage.createFolder(control);
        Path lock = Files.createDirectory(control.resolve("lock"));
        assertThrows(IOException.class, () -> storage.lifecycleObjects(home, "control", "lock"));
        assertTrue(Files.isDirectory(lock));
    }

    /** The home is the user's and is not judged: its group may write it. What is below it is the product's, and a control object whose permission bits changed is refused and never repaired. */
    @Test
    void lifecycleUsesAHomeItsGroupMayWriteAndRejectsChangedControlPermissions() throws Exception {
        Path home = Files.createDirectory(folder.resolve("home"));
        assumeTrue(Files.getFileStore(home).supportsFileAttributeView("posix"), "needs permission bits");
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwxrwx---"));
        var objects = storage.lifecycleObjects(home, "control", "lock");
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwx---rwx"));
        assertEquals(3, objects.identities().length, "a home that others may write is the user's own affair");
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwx------"));
        Path lock = objects.file();
        Files.writeString(lock, "preserve");
        Files.setPosixFilePermissions(lock, PosixFilePermissions.fromString("rw-r--r--"));
        assertThrows(IOException.class, objects::identities);
        assertThrows(IOException.class, () -> storage.lifecycleObjects(home, "control", "lock"));
        assertEquals("preserve", Files.readString(lock));
        assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(lock)));
    }

    /** A home that is reached through a link (a home under a linked folder, a profile folder that is a junction) is used: the real path is resolved once and the control objects are below it. */
    @Test
    void lifecycleUsesAHomeReachedThroughALinkAndRefusesALinkBelowIt() throws Exception {
        Path realHome = Files.createDirectory(folder.resolve("real-home"));
        Path linkedHome = folder.resolve("linked-home");
        LinkFixtures.directoryLink(linkedHome, realHome);
        var objects = storage.lifecycleObjects(linkedHome, "control", "lock");
        assertEquals(realHome.toRealPath().resolve("control").resolve("lock"), objects.file());
        assertEquals(3, objects.identities().length);
        assertTrue(Files.isRegularFile(realHome.resolve("control").resolve("lock")));

        Path otherHome = Files.createDirectory(folder.resolve("other-home"));
        Path target = Files.createDirectory(folder.resolve("elsewhere"));
        LinkFixtures.directoryLink(otherHome.resolve("control"), target);
        assertThrows(IOException.class, () -> storage.lifecycleObjects(otherHome, "control", "lock"));
        try (var children = Files.list(target)) {
            assertEquals(0, children.count(), "what the link points at is not touched");
        }
    }
}
