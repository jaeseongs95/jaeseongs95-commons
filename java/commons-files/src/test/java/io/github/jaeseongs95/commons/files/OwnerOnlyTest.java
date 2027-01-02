// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a folder or a file is created with ({@link OwnerOnly}) passes the check that reads it back, and the probe file of the owner leaves nothing behind. */
@VeridgerKind("UNIT")
class OwnerOnlyTest {
    private static final String PREFIX = ".owner-probe-test-";

    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0663")
    void aFolderAndAFileMadeWithTheAccessOfTheirOwnerAreAcceptedByTheCheck() throws IOException {
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(work.resolve("any"), PREFIX);
        OwnerOnly protection = new OwnerOnly(AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);

        Path folder = Files.createDirectory(work.resolve("private"), protection.creation(work, true));
        Path file = Files.createFile(folder.resolve("secret"), protection.creation(folder, false));

        assertEquals(java.util.List.of(), protection.inspect(folder, true));
        assertEquals(java.util.List.of(), protection.inspect(file, false));
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(List.of(file), left.toList(), "no probe file stays");
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0009")
    void aRelativePathOfOneMissingNameIsAskedOfTheCurrentFolder() throws IOException {
        Path missing = Path.of("owner-only-missing-" + UUID.randomUUID());
        assumeTrue(Files.notExists(missing, LinkOption.NOFOLLOW_LINKS), "the name must not be there");
        Path current = Path.of("").toAbsolutePath();

        assertEquals(FileKind.of(current), FileKind.of(missing));
        // ownerOfNewFiles makes a short-lived probe file in the current folder (the module's folder in a Gradle run) and deletes it.
        assertEquals(OwnerOnly.ownerOfNewFiles(current.resolve(missing), PREFIX), OwnerOnly.ownerOfNewFiles(missing, PREFIX));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0664")
    void theKindClimbsPastDanglingDirectoryLinks() throws IOException {
        Path link = work.resolve("dangling-dir");
        LinkFixtures.danglingDirectoryLink(link, work.resolve("missing-target"));
        try {
            assertEquals(FileKind.of(work), FileKind.of(link));
            assertEquals(FileKind.of(work), FileKind.of(link.resolve("child")));
        } finally {
            Files.deleteIfExists(link);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0665")
    void theKindClimbsPastDanglingFileSymbolicLinks() throws IOException {
        Path link = LinkFixtures.symbolicLink(work.resolve("dangling-file"), work.resolve("missing.txt"));
        try {
            assertEquals(FileKind.of(work), FileKind.of(link));
        } finally {
            Files.deleteIfExists(link);
        }
    }
}
