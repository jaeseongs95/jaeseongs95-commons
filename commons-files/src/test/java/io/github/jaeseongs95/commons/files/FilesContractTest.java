// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.files.PortablePathException.Reason;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** The three promises of the module that hold in the same way on every system: a failed write changes nothing, a private file is its owner's alone, a path outside the folder is refused. */
@VeridgerKind("UNIT")
class FilesContractTest {
    private static final String PREFIX = ".contract-probe-";

    @TempDir
    Path work;

    @Test
    @VeridgerCase("CF-TC-UNIT-0002")
    void aFailedWriteKeepsTheOldContentAndPrivateFilesAndTheWorkFolderStayClosed() throws IOException {
        Path target = Files.writeString(work.resolve("state"), "old");
        assertThrows(IOException.class, () -> AtomicFiles.replace(work.resolve("no-draft.tmp"), target));
        assertEquals("old", Files.readString(target));

        OwnerOnly.Kind kind = OwnerOnly.kindOf(work).orElseThrow();
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(work.resolve("any"), PREFIX);
        Path folder = Files.createDirectory(work.resolve("private"), OwnerOnly.folderAccess(kind, owner));
        Path file = Files.createFile(folder.resolve("secret"), OwnerOnly.fileAccess(kind, owner));
        assertEquals(java.util.Optional.empty(), OwnerOnly.violation(folder, true, PREFIX));
        assertEquals(java.util.Optional.empty(), OwnerOnly.violation(file, false, PREFIX));

        assertEquals(Reason.OUTSIDE_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.relativize(folder, folder.resolve("..").resolve("state"))).reason());
        assertThrows(PortablePathException.class, () -> PortablePath.parse("../state"));
    }
}
