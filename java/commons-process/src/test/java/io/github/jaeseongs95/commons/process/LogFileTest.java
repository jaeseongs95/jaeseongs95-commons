// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class LogFileTest {
    @TempDir
    Path temporary;

    @Test
    @VeridgerCase("CF-TC-UNIT-0845")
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
    @VeridgerCase("CF-TC-UNIT-0846")
    void zeroLimitMarksNonEmptyWriteTruncatedWithoutWriting() throws IOException {
        Path path = temporary.resolve("zero.log");
        try (LogFile log = LogFile.create(path, 0)) {
            log.write("x".getBytes(StandardCharsets.UTF_8), 1);
            assertTrue(log.truncated());
        }
        assertArrayEquals(new byte[0], Files.readAllBytes(path));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0847")
    void writeAfterCloseMarksTruncated() throws IOException {
        Path path = temporary.resolve("closed.log");
        LogFile log = LogFile.create(path, 100);
        log.close();
        log.close();
        log.write("after".getBytes(StandardCharsets.UTF_8), 5);
        assertTrue(log.truncated());
        assertArrayEquals(new byte[0], Files.readAllBytes(path));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0848")
    void rejectsNegativeLimitIncluding32BitOverflowTrapAndInvalidWriteArguments() throws IOException {
        assertThrows(NullPointerException.class, () -> {
            try (LogFile log = LogFile.create(nullValue(), 10)) {
                fail("expected NullPointerException, got " + log);
            }
        });
        assertThrows(IllegalArgumentException.class, () -> {
            try (LogFile log = LogFile.create(temporary.resolve("neg1.log"), -1)) {
                fail("expected IllegalArgumentException, got " + log);
            }
        });
        assertThrows(IllegalArgumentException.class, () -> {
            try (LogFile log = LogFile.create(temporary.resolve("neg32.log"), -(1L << 32) + 1)) {
                fail("expected IllegalArgumentException, got " + log);
            }
        });

        Path path = temporary.resolve("valid.log");
        try (LogFile log = LogFile.create(path, 10)) {
            assertThrows(NullPointerException.class, () -> log.write(nullValue(), 0));
            assertThrows(IllegalArgumentException.class, () -> log.write(new byte[3], -1));
            assertThrows(IllegalArgumentException.class, () -> log.write(new byte[3], 4));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0350")
    void aLogFileIsItsOwnersAloneUnlessOtherAttributesAreGiven() throws IOException {
        Assumptions.assumeTrue(temporary.getFileSystem().supportedFileAttributeViews().contains("posix"), "needs POSIX permissions");
        Path owners = temporary.resolve("owners.log");
        LogFile.create(owners, 10).close();
        assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(owners));
        Path given = temporary.resolve("given.log");
        LogFile.create(given, 10, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("r--------"))).close();
        assertEquals(PosixFilePermissions.fromString("r--------"), Files.getPosixFilePermissions(given));
    }
}
