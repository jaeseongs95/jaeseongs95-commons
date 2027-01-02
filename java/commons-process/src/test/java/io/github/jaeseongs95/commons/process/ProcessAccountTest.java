// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.OwnerOnly;

@VeridgerKind("UNIT")
class ProcessAccountTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0357")
    void theAccountOfThisProcessIsTheOwnerOfWhatItMakes(@TempDir Path folder) throws IOException {
        Path made = Files.createFile(folder.resolve("made"));
        String account = ProcessHandle.current().info().user().orElseThrow();

        assertEquals(made.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(account), ProcessAccount.principal(made.getFileSystem()));
        // the owner of a new file is not always the account: an elevated process on Windows makes files of the administrators
        assertEquals(Files.getOwner(made), OwnerOnly.ownerOfNewFiles(folder.resolve("next"), ".owner-"));
        assertEquals(ProcessAccount.name(), ProcessAccount.nameOf(ProcessHandle.current()));
    }
}
