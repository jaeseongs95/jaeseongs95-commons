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

@VeridgerKind("UNIT")
class ProcessAccountTest {

    @Test
    @VeridgerCase("CF-TC-UNIT-0357")
    void theAccountOfThisProcessIsTheOwnerOfWhatItMakes(@TempDir Path folder) throws IOException {
        Path made = Files.createFile(folder.resolve("made"));

        assertEquals(Files.getOwner(made), ProcessAccount.principal(made.getFileSystem()));
        assertEquals(ProcessAccount.name(), ProcessAccount.nameOf(ProcessHandle.current()));
    }
}
