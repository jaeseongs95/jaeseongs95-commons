// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/**
 * A real link of the host (a symbolic link where this account can make one, else a directory junction) is never followed: what it points at is read before and after and stays as it
 * was.
 */
@VeridgerKind("CLI")
class FilesLinkTest {

    private static FileKind kindOf(Path path) throws IOException {
        return FileKind.of(path).orElseThrow();
    }

    /** What a change through a link could alter on its target: the access list and the read-only flag, or the mode. */
    private static Object protectionOf(Path target) throws IOException {
        if (kindOf(target) == FileKind.ACL) {
            return List.of(Files.getFileAttributeView(target, AclFileAttributeView.class).getAcl(), Files.getAttribute(target, "dos:readonly", LinkOption.NOFOLLOW_LINKS));
        }
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(target, LinkOption.NOFOLLOW_LINKS));
    }

    private static Path openFolder(Path temp) throws IOException {
        Path target = Files.createDirectory(temp.resolve("target"));
        if (kindOf(target) == FileKind.ACL) {
            ForeignAccess.grantRead(target);
        } else {
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        return target;
    }

    private static Path link(Path temp, Path target) throws IOException {
        Path link = temp.resolve("link");
        LinkFixtures.directoryLink(link, target);
        return link;
    }

    private static void assertRefusedAndTargetUnchanged(Path target, Executable... changes) throws IOException {
        Object before = protectionOf(target);
        for (Executable change : changes) {
            assertThrows(FileSystemException.class, change);
        }
        assertEquals(before, protectionOf(target));
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0006")
    void theModesRefuseALink(@TempDir Path temp) throws IOException {
        Path target = openFolder(temp);
        Path link = link(temp, target);
        assertRefusedAndTargetUnchanged(target, () -> FileModes.makeReadOnly(link), () -> FileModes.makeWritable(link), () -> FileModes.makePrivate(link));
        if (kindOf(target) == FileKind.POSIX) {
            Set<PosixFilePermission> privateMode = PosixFilePermissions.fromString(FileModes.PRIVATE);
            Path dangling = Files.createSymbolicLink(temp.resolve("dangling"), temp.resolve("missing"));
            assertRefusedAndTargetUnchanged(target, () -> FileModes.apply(link, FileModes.PRIVATE), () -> FileModes.apply(link, privateMode),
                    () -> FileModes.apply(dangling, FileModes.PRIVATE), () -> FileModes.makeReadOnly(dangling));
        }
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0007")
    void theProtectionRefusesALink(@TempDir Path temp) throws IOException {
        Path target = openFolder(temp);
        Path link = link(temp, target);
        OwnerOnly protection = new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(target.resolve("any"), ".link-probe-"), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);

        assertRefusedAndTargetUnchanged(target, () -> protection.inspect(link, true), () -> protection.repair(link, true), () -> protection.settleNew(link));
        assertFalse(protection.inspect(target, true).isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-CLI-0008")
    void thePosixAccessRefusesALink(@TempDir Path temp) throws IOException {
        Path target = Files.createDirectory(temp.resolve("real"));
        Path link = link(temp, target);
        if (kindOf(target) == FileKind.POSIX) {
            PosixAccess.State before = PosixAccess.read(target);
            assertRefusedAndTargetUnchanged(target, () -> PosixAccess.read(link),
                    () -> PosixAccess.give(link, FileModes.PRIVATE_DIRECTORY, null, null), () -> PosixAccess.restore(link, before));
        } else {
            PosixAccess.State anything = new PosixAccess.State(Files.getOwner(target), () -> "group", Set.of());
            Object untouched = protectionOf(target);
            // Without permission bits the refusal is that of the volume, before the link is looked at; the target stays either way.
            for (Executable change : new Executable[] {() -> PosixAccess.give(link, FileModes.PRIVATE_DIRECTORY, null, null), () -> PosixAccess.restore(link, anything)}) {
                IOException refused = assertThrows(IOException.class, change);
                assertTrue(refused.getMessage().contains("no POSIX permissions"), refused.getMessage());
            }
            assertEquals(untouched, protectionOf(target));
        }
    }
}
