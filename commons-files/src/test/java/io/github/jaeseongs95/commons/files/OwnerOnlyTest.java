// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What a folder or a file is created with ({@link OwnerOnly}) passes the check that reads it back, and the probe file of the owner leaves nothing behind. */
class OwnerOnlyTest {
    private static final String PREFIX = ".owner-probe-test-";

    @TempDir
    Path work;

    @Test
    void aFolderAndAFileMadeWithTheAccessOfTheirOwnerAreAcceptedByTheCheck() throws IOException {
        OwnerOnly.Kind kind = OwnerOnly.kindOf(work).orElseThrow();
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(work.resolve("any"), PREFIX);

        Path folder = Files.createDirectory(work.resolve("private"), OwnerOnly.folderAccess(kind, owner));
        Path file = Files.createFile(folder.resolve("secret"), OwnerOnly.fileAccess(kind, owner));

        assertEquals(java.util.Optional.empty(), OwnerOnly.violation(folder, true, PREFIX));
        assertEquals(java.util.Optional.empty(), OwnerOnly.violation(file, false, PREFIX));
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(List.of(file), left.toList(), "no probe file stays");
        }
    }
}
