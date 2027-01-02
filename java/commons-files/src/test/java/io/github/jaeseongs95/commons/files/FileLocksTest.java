// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class FileLocksTest {
    @TempDir
    Path folder;

    /**
     * A lock that another channel of this JVM holds is answered as a lock that someone else holds ({@code null}), not by the JDK's unchecked exception, so every
     * caller has one question to ask.
     */
    @Test
    @VeridgerCase("CF-TC-UNIT-0627")
    void aLockHeldByAnotherChannelOfThisJvmIsAnsweredWithNull() throws Exception {
        Path file = Files.createFile(folder.resolve("held.lock"));
        try (FileChannel first = FileChannel.open(file, StandardOpenOption.WRITE);
                FileChannel second = FileChannel.open(file, StandardOpenOption.WRITE)) {
            FileLock held = FileLocks.tryLock(first);
            assertNotNull(held);
            assertNull(FileLocks.tryLock(second));
            held.release();
            FileLock afterRelease = FileLocks.tryLock(second);
            assertNotNull(afterRelease);
            afterRelease.release();
        }
    }

    /** A channel that cannot lock at all (it is closed) is a failure of the caller's file, and stays an {@link IOException}. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0628")
    void aClosedChannelIsAFailureAndNotAHeldLock() throws Exception {
        Path file = Files.createFile(folder.resolve("closed.lock"));
        FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE);
        channel.close();
        assertThrows(IOException.class, () -> FileLocks.tryLock(channel));
    }
}
