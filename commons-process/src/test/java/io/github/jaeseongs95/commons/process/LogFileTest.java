// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogFileTest {
    @TempDir
    Path temporary;

    @Test
    void writesUpToLimitAndMarksTruncation() throws IOException {
        Path path = temporary.resolve("run.log");
        try (LogFile log = LogFile.create(path, 5)) {
            log.write(new byte[0], 0);
            assertFalse(log.truncated());
            log.write("abc".getBytes(StandardCharsets.UTF_8), 3);
            assertFalse(log.truncated());
            log.write("defg".getBytes(StandardCharsets.UTF_8), 4);
            assertTrue(log.truncated());
        }
        assertArrayEquals("abcde".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(path));
    }

    @Test
    void zeroLimitMarksNonEmptyWriteTruncatedWithoutWriting() throws IOException {
        Path path = temporary.resolve("zero.log");
        try (LogFile log = LogFile.create(path, 0)) {
            log.write("x".getBytes(StandardCharsets.UTF_8), 1);
            assertTrue(log.truncated());
        }
        assertArrayEquals(new byte[0], Files.readAllBytes(path));
    }

    @Test
    void writeAfterCloseMarksTruncated() throws IOException {
        Path path = temporary.resolve("closed.log");
        LogFile log = LogFile.create(path, 100);
        log.close();
        log.close();
        log.write("after".getBytes(StandardCharsets.UTF_8), 5);
        assertTrue(log.truncated());
        assertArrayEquals(new byte[0], Files.readAllBytes(path));
    }

    @Test
    void rejectsNegativeLimitIncluding32BitOverflowTrapAndInvalidWriteArguments() throws IOException {
        assertThrows(NullPointerException.class, () -> LogFile.create(null, 10));
        assertThrows(IllegalArgumentException.class, () -> LogFile.create(temporary.resolve("neg1.log"), -1));
        assertThrows(IllegalArgumentException.class, () -> LogFile.create(temporary.resolve("neg32.log"), -(1L << 32) + 1));

        Path path = temporary.resolve("valid.log");
        try (LogFile log = LogFile.create(path, 10)) {
            assertThrows(NullPointerException.class, () -> log.write(null, 0));
            assertThrows(IllegalArgumentException.class, () -> log.write(new byte[3], -1));
            assertThrows(IllegalArgumentException.class, () -> log.write(new byte[3], 4));
        }
    }
}
