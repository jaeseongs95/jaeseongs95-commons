// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.InMemoryFileSystem;

/** The owner, the group and the mode that are given, read first and put back; a link is never followed. */
@VeridgerKind("UNIT")
class PosixAccessTest {

    private static final InMemoryFileSystem.Account SERVICE = new InMemoryFileSystem.Account("service");
    private static final InMemoryFileSystem.Group SERVICE_GROUP = new InMemoryFileSystem.Group("service");

    private final InMemoryFileSystem files = new InMemoryFileSystem(InMemoryFileSystem.POSIX);

    private InMemoryFileSystem.Node folder(String name) {
        return files.add(files.path(name), true);
    }

    private static boolean posixHost(Path path) throws IOException {
        return FileKind.of(path).filter(FileKind.POSIX::equals).isPresent();
    }

    private static int changes(InMemoryFileSystem.Node node) {
        return node.ownerChanges + node.groupChanges + node.permissionChanges;
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0296")
    void giveSetsTheModeAndOnlyTheGivenOwnerAndGroup() throws IOException {
        InMemoryFileSystem.Node all = folder("/etc/app");
        InMemoryFileSystem.Node modeOnly = folder("/opt/app");
        InMemoryFileSystem.Node groupOnly = folder("/etc/app/drivers");
        InMemoryFileSystem.Node ownerOnly = folder("/var/app");

        PosixAccess.give(files.path("/etc/app"), FileModes.PRIVATE_DIRECTORY, SERVICE, SERVICE_GROUP);
        PosixAccess.give(files.path("/opt/app"), "rwxr-xr-x", null, null);
        PosixAccess.give(files.path("/etc/app/drivers"), "rwxr-x---", null, SERVICE_GROUP);
        PosixAccess.give(files.path("/var/app"), "rwx------", SERVICE, null);

        assertEquals(SERVICE, all.owner);
        assertEquals(SERVICE_GROUP, all.group);
        assertEquals("rwx------", PosixFilePermissions.toString(all.permissions));
        assertEquals(0, modeOnly.ownerChanges + modeOnly.groupChanges);
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(modeOnly.permissions));
        assertEquals(1, modeOnly.permissionChanges);
        assertEquals(SERVICE_GROUP, groupOnly.group);
        assertEquals(0, groupOnly.ownerChanges);
        assertEquals(SERVICE, ownerOnly.owner);
        assertEquals(0, ownerOnly.groupChanges);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0297")
    void giveRefusesASymbolicLink() {
        InMemoryFileSystem.Node node = files.add(files.path("/etc/app-link"), false);
        node.link = true;

        FileSystemException refused = assertThrows(FileSystemException.class,
                () -> PosixAccess.give(files.path("/etc/app-link"), FileModes.PRIVATE_DIRECTORY, SERVICE, SERVICE_GROUP));
        assertTrue(refused.getMessage().contains("symbolic link"));
        assertEquals(0, changes(node));
    }

    // TODO-CASE give refuses a reparse point and changes nothing
    @Test
    void giveRefusesAReparsePoint() {
        InMemoryFileSystem.Node node = folder("/etc/junction");
        node.other = true;

        FileSystemException refused = assertThrows(FileSystemException.class,
                () -> PosixAccess.give(files.path("/etc/junction"), FileModes.PRIVATE_DIRECTORY, SERVICE, SERVICE_GROUP));
        assertTrue(refused.getMessage().contains("reparse point"));
        assertThrows(FileSystemException.class, () -> PosixAccess.read(files.path("/etc/junction")));
        assertEquals(0, changes(node));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0298")
    void giveRefusesAMissingPath() {
        assertThrows(NoSuchFileException.class, () -> PosixAccess.give(files.path("/missing"), FileModes.PRIVATE, null, null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0299")
    void readChangesNothing() throws IOException {
        InMemoryFileSystem.Node node = folder("/etc/app");
        node.owner = SERVICE;
        node.group = SERVICE_GROUP;
        node.permissions = PosixFilePermissions.fromString("rwxr-x---");

        assertEquals(new PosixAccess.State(SERVICE, SERVICE_GROUP, PosixFilePermissions.fromString("rwxr-x---")), PosixAccess.read(files.path("/etc/app")));
        assertEquals("rwxr-x---", PosixAccess.read(files.path("/etc/app")).modeText());
        assertEquals(0, changes(node));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0300")
    void aFileSystemWithoutPosixPermissionsIsRefused() {
        try (InMemoryFileSystem acl = new InMemoryFileSystem(InMemoryFileSystem.ACL)) {
            Path folder = acl.path("/folder");
            acl.add(folder, true);
            PosixAccess.State saved = new PosixAccess.State(SERVICE, SERVICE_GROUP, PosixFilePermissions.fromString("rwx------"));

            IOException given = assertThrows(IOException.class, () -> PosixAccess.give(folder, FileModes.PRIVATE_DIRECTORY, SERVICE, SERVICE_GROUP));
            assertEquals(IOException.class, given.getClass());
            assertTrue(given.getMessage().contains("no POSIX permissions"));
            IOException restored = assertThrows(IOException.class, () -> PosixAccess.restore(folder, saved));
            assertEquals(IOException.class, restored.getClass());
            assertTrue(restored.getMessage().contains("no POSIX permissions"));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0301")
    void readRefusesSymbolicLinkAndOther() {
        files.add(files.path("/link"), false).link = true;
        files.add(files.path("/other"), false).other = true;

        assertTrue(assertThrows(FileSystemException.class, () -> PosixAccess.read(files.path("/link"))).getMessage().contains("symbolic link"));
        assertTrue(assertThrows(FileSystemException.class, () -> PosixAccess.read(files.path("/other"))).getMessage().contains("reparse point"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0302")
    void restorePutsBackWhatChanged() throws IOException {
        InMemoryFileSystem.Node node = folder("/etc/app");
        Path path = files.path("/etc/app");
        PosixAccess.State saved = PosixAccess.read(path);

        PosixAccess.give(path, FileModes.PRIVATE_DIRECTORY, SERVICE, SERVICE_GROUP);
        PosixAccess.restore(path, saved);
        PosixAccess.restore(path, saved);

        assertEquals(saved, PosixAccess.read(path));
        assertEquals(2, node.ownerChanges);
        assertEquals(2, node.groupChanges);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0303")
    void restoreOfAChangedModeOnly() throws IOException {
        InMemoryFileSystem.Node node = folder("/etc/app");
        Path path = files.path("/etc/app");
        PosixAccess.State saved = PosixAccess.read(path);
        node.permissions = PosixFilePermissions.fromString("rwx------");

        PosixAccess.restore(path, saved);

        assertEquals(saved.mode(), node.permissions);
        assertEquals(0, node.ownerChanges + node.groupChanges);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0304")
    void restoreRefusesASymbolicLink() throws IOException {
        InMemoryFileSystem.Node node = folder("/etc/app");
        Path path = files.path("/etc/app");
        PosixAccess.State saved = PosixAccess.read(path);
        node.permissions = PosixFilePermissions.fromString("rwx------");
        node.link = true;
        node.directory = false;

        assertTrue(assertThrows(FileSystemException.class, () -> PosixAccess.restore(path, saved)).getMessage().contains("symbolic link"));
        assertEquals(0, node.permissionChanges);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0305")
    void onAPosixHost(@TempDir Path temp) throws IOException {
        assumeTrue(posixHost(temp), "modes exist on a POSIX file system only");
        Path folder = Files.createDirectory(temp.resolve("folder"));
        Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-xr-x"));
        PosixAccess.State before = PosixAccess.read(folder);
        UserPrincipal owner = Files.getOwner(folder);
        PosixFileAttributes attributes = Files.readAttributes(folder, PosixFileAttributes.class);

        PosixAccess.give(folder, FileModes.PRIVATE_DIRECTORY, owner, attributes.group());
        assertEquals(new PosixAccess.State(owner, attributes.group(), PosixFilePermissions.fromString(FileModes.PRIVATE_DIRECTORY)), PosixAccess.read(folder));
        PosixAccess.restore(folder, before);
        assertEquals(before, PosixAccess.read(folder));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0306")
    void modeAloneOnAPosixHost(@TempDir Path temp) throws IOException {
        assumeTrue(posixHost(temp), "modes exist on a POSIX file system only");
        Path folder = Files.createDirectory(temp.resolve("folder"));
        PosixAccess.State before = PosixAccess.read(folder);

        PosixAccess.give(folder, "rwxr-x---", null, null);

        assertEquals(new PosixAccess.State(before.owner(), before.group(), PosixFilePermissions.fromString("rwxr-x---")), PosixAccess.read(folder));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0307")
    void aLinkOfAPosixHost(@TempDir Path temp) throws IOException {
        assumeTrue(posixHost(temp), "modes exist on a POSIX file system only");
        Path target = Files.createDirectory(temp.resolve("target"));
        Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rwxr-xr-x"));
        PosixAccess.State state = PosixAccess.read(target);
        Path link = Files.createSymbolicLink(temp.resolve("link"), target);

        assertThrows(FileSystemException.class, () -> PosixAccess.give(link, FileModes.PRIVATE_DIRECTORY, null, null));
        assertThrows(FileSystemException.class, () -> PosixAccess.restore(link, state));
        assertEquals("rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(target, LinkOption.NOFOLLOW_LINKS)));
    }
}
