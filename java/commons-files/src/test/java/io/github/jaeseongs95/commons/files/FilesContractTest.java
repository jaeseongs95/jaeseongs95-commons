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
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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

        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(work.resolve("any"), PREFIX);
        OwnerOnly protection = new OwnerOnly(AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        Path folder = Files.createDirectory(work.resolve("private"), protection.creation(work, true));
        Path file = Files.createFile(folder.resolve("secret"), protection.creation(folder, false));
        assertEquals(java.util.List.of(), protection.inspect(folder, true));
        assertEquals(java.util.List.of(), protection.inspect(file, false));

        assertEquals(Reason.OUTSIDE_ROOT, assertThrows(PortablePathException.class, () -> PortablePath.relativize(folder, folder.resolve("..").resolve("state"))).reason());
        assertThrows(PortablePathException.class, () -> PortablePath.parse("../state"));
    }
}
