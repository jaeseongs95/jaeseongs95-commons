// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The check of a folder or a file that holds a secret: private files are read back each time ({@link OwnerOnly#requireFile}, {@link OwnerOnly#requireFolder}). */
@VeridgerKind("UNIT")
class OwnerOnlyCheckTest {
    private static final String PREFIX = ".owner-probe-test-";

    @TempDir
    Path temporary;

    @Test
    void aFileThatAnotherAccountWasGivenAccessToIsFoundAndSetBackToTheUserAlone() throws IOException {
        Path file = Files.writeString(temporary.resolve("token"), "secret");
        OwnerOnly.requireFile(file, PREFIX);
        assertEquals(Optional.empty(), OwnerOnly.violation(file, false, PREFIX));
        ForeignAccess.grant(file);

        assertEquals(Optional.of(OwnerOnly.Problem.OTHER_ACCESS), OwnerOnly.violation(file, false, PREFIX));
        assertTrue(ForeignAccess.isOpenToOthers(file), "looking changes nothing");

        OwnerOnly.requireFile(file, PREFIX);

        assertFalse(ForeignAccess.isOpenToOthers(file), "the access of the other account is gone");
        assertEquals("secret", Files.readString(file), "the user still reads it");
    }

    @Test
    void aFolderThatAnotherAccountWasGivenAccessToIsSetBackToTheUserAlone() throws IOException {
        Path folder = Files.createDirectory(temporary.resolve("state"));
        ForeignAccess.grant(folder);

        OwnerOnly.requireFolder(folder, PREFIX);

        assertFalse(ForeignAccess.isOpenToOthers(folder));
        Files.writeString(folder.resolve("after"), "the user still writes in it");
    }

    @Test
    void aLinkToAPrivateFolderIsRefused() throws IOException {
        Path target = Files.createDirectory(temporary.resolve("target"));
        Path link = temporary.resolve("link");
        LinkFixtures.directoryLink(link, target);

        OwnerOnly.RefusedException refused = assertThrows(OwnerOnly.RefusedException.class, () -> OwnerOnly.requireFolder(link, PREFIX));

        assertEquals(OwnerOnly.Problem.LINK, refused.problem());
        assertFalse(refused.getMessage().contains("PRIVATE_FILE_REFUSED"));
        assertTrue(refused.getMessage().contains("LINK"));
    }

    @Test
    void prefixValidationRejectsShortAndUnsafePrefixes() {
        Path file = temporary.resolve("file");
        for (String bad : new String[] {"", "a", "ab", "a/b", "a\\b", "a..b", "a\0b"}) {
            assertThrows(IllegalArgumentException.class, () -> OwnerOnly.requireFolder(temporary, bad), bad);
            assertThrows(IllegalArgumentException.class, () -> OwnerOnly.requireFile(file, bad), bad);
            assertThrows(IllegalArgumentException.class, () -> OwnerOnly.ownerOfNewFiles(file, bad), bad);
        }
        assertThrows(NullPointerException.class, () -> OwnerOnly.requireFolder(temporary, (String) nullValue()));
        assertThrows(NullPointerException.class, () -> OwnerOnly.requireFile(file, (String) nullValue()));
        assertThrows(NullPointerException.class, () -> OwnerOnly.ownerOfNewFiles(file, nullValue()));
        assertThrows(NullPointerException.class, () -> OwnerOnly.ownerOfNewFiles(nullValue(), PREFIX));
    }

    @Test
    void userPrincipalOverloadsCheckWithoutCreatingProbeFiles() throws IOException {
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(temporary.resolve("any"), PREFIX);
        Path folder = Files.createDirectory(temporary.resolve("owned"));
        Path file = Files.writeString(folder.resolve("secret"), "value");
        OwnerOnly.requireFolder(folder, owner);
        OwnerOnly.requireFile(file, owner);
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(1, left.count(), "no probe file should be created");
        }
        UserPrincipal stranger = () -> "definitely-another-owner";
        assertEquals(OwnerOnly.Problem.NOT_OWNER, assertThrows(OwnerOnly.RefusedException.class, () -> OwnerOnly.requireFolder(folder, stranger)).problem());
        assertEquals(OwnerOnly.Problem.NOT_OWNER, assertThrows(OwnerOnly.RefusedException.class, () -> OwnerOnly.requireFile(file, stranger)).problem());
    }

    @Test
    void readOnlyOwnedFolderAndModifiedTimeAreHandledSymmetrically() throws IOException {
        boolean posix = Files.getFileStore(temporary).supportsFileAttributeView("posix");
        Path folder = Files.createDirectory(temporary.resolve("mtime-dir"));
        OwnerOnly.requireFolder(folder, PREFIX);
        FileTime earlier = FileTime.from(Instant.now().minusSeconds(60));
        Files.setLastModifiedTime(folder, earlier);
        OwnerOnly.requireFolder(folder, PREFIX);
        assertEquals(earlier.toInstant().getEpochSecond(), Files.getLastModifiedTime(folder).toInstant().getEpochSecond());

        // ownerOfNewFiles must also preserve the directory modification time.
        Files.setLastModifiedTime(folder, earlier);
        OwnerOnly.ownerOfNewFiles(folder.resolve("probe-target"), PREFIX);
        assertEquals(earlier.toInstant().getEpochSecond(), Files.getLastModifiedTime(folder).toInstant().getEpochSecond());

        // Read-only owned directory (POSIX mode or Windows ACL / relative path).
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path localDir = Files.createTempDirectory(cwd.resolve("build"), "owner-ro-rel-");
        try {
            OwnerOnly.requireFolder(localDir, PREFIX);
            Path relative = cwd.relativize(localDir);
            if (posix) {
                Files.setPosixFilePermissions(localDir, PosixFilePermissions.fromString("r-x------"));
                try {
                    OwnerOnly.requireFolder(localDir, PREFIX);
                    OwnerOnly.requireFolder(relative, PREFIX);
                } finally {
                    Files.setPosixFilePermissions(localDir, PosixFilePermissions.fromString("rwx------"));
                }
            } else {
                java.nio.file.attribute.AclFileAttributeView view = Files.getFileAttributeView(localDir, java.nio.file.attribute.AclFileAttributeView.class);
                java.util.List<java.nio.file.attribute.AclEntry> saved = view.getAcl();
                java.nio.file.attribute.UserPrincipal owner = Files.getOwner(localDir);
                try {
                    java.nio.file.attribute.AclEntry readOnly = java.nio.file.attribute.AclEntry.newBuilder()
                            .setType(java.nio.file.attribute.AclEntryType.ALLOW)
                            .setPrincipal(owner)
                            .setPermissions(java.util.EnumSet.of(
                                    java.nio.file.attribute.AclEntryPermission.READ_DATA,
                                    java.nio.file.attribute.AclEntryPermission.READ_ATTRIBUTES,
                                    java.nio.file.attribute.AclEntryPermission.READ_NAMED_ATTRS,
                                    java.nio.file.attribute.AclEntryPermission.READ_ACL,
                                    java.nio.file.attribute.AclEntryPermission.SYNCHRONIZE))
                            .build();
                    view.setAcl(java.util.List.of(readOnly));
                    OwnerOnly.requireFolder(localDir, PREFIX);
                    OwnerOnly.requireFolder(relative, PREFIX);
                } finally {
                    view.setAcl(saved);
                }
            }
        } finally {
            Files.deleteIfExists(localDir);
        }
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    void aFolderWhereAFileIsExpectedIsRefused() throws IOException {
        Path folder = Files.createDirectory(temporary.resolve("state"));

        assertEquals(Optional.of(OwnerOnly.Problem.WRONG_KIND), OwnerOnly.violation(folder, false, PREFIX));
    }

    /** The root of the file system is the superuser's: to anyone else it is another account's folder, however the system says who may use it. */
    @Test
    void theFolderOfTheSuperuserIsNotTheUsers() throws IOException {
        Path root = temporary.toAbsolutePath().getRoot();
        Path own = Files.writeString(temporary.resolve("own"), "");
        // A process of the superuser is the user of that folder, and then only its access of others is wrong. Looking changes nothing, whoever runs this.
        boolean superuser = Files.getOwner(own).equals(Files.getOwner(root));

        assertEquals(Optional.of(superuser ? OwnerOnly.Problem.OTHER_ACCESS : OwnerOnly.Problem.NOT_OWNER), OwnerOnly.violation(root, true, PREFIX));
    }
}
