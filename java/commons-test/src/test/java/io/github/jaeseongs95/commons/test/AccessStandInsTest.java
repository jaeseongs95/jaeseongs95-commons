// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.crypto.LocalPrivateStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the access fixtures say of a private file and of one that was opened. */
@VeridgerKind("SEC")
class AccessStandInsTest {
    @TempDir
    Path work;

    // TODO-CASE A file made private is its owner's alone, and opening it to others is reported by both questions.
    @Test
    void aPrivateFileIsOwnerOnlyAndAnOpenedOneIsNot() throws IOException {
        Path file = work.resolve("private");
        new LocalPrivateStorage(new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(file, ".probe-"))), LocalPrivateStorage.ReadCheck.NONE, 1024).createFile(file);
        assertTrue(ForeignAccess.isOwnerOnly(file));

        ForeignAccess.grant(file);

        assertFalse(ForeignAccess.isOwnerOnly(file));
        assertTrue(ForeignAccess.isOpenToOthers(file));
    }

    // TODO-CASE A folder can be opened to others and is then reported so.
    @Test
    void aFolderThatWasOpenedIsReported() throws IOException {
        Path folder = Files.createDirectory(work.resolve("folder"));

        ForeignAccess.grant(folder);

        assertTrue(ForeignAccess.isOpenToOthers(folder));
    }
}
