// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProcessAccountTest {

    // TODO-CASE The account of this process is a principal that equals the owner of a file it makes.
    @Test
    void theAccountOfThisProcessIsTheOwnerOfWhatItMakes(@TempDir Path folder) throws IOException {
        Path made = Files.createFile(folder.resolve("made"));

        assertEquals(Files.getOwner(made), ProcessAccount.principal(made.getFileSystem()));
        assertEquals(ProcessAccount.name(), ProcessAccount.nameOf(ProcessHandle.current()));
    }
}
