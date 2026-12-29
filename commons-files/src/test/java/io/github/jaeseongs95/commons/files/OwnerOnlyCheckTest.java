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
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The check of a folder or a file that holds a secret: private files are read back each time ({@link OwnerOnly#requireFile}, {@link OwnerOnly#requireFolder}). */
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
