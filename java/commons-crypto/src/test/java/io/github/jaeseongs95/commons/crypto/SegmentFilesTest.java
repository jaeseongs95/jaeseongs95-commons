// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Segments on disk: what is read back, and how a cut or damaged file is told before memory is asked for it. */
@VeridgerKind("SEC")
class SegmentFilesTest {
    private static final byte[] STORAGE_KEY = SegmentCipher.aadPrefix("storage-key");
    private static final int MOST = 64;

    @TempDir
    Path work;

    private final SecureRandom random = new SecureRandom();
    private final SegmentCipher cipher = new SegmentCipher(random);
    private final SecretKey key = randomKey();

    private SecretKey randomKey() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return new SecretKeySpec(bytes, "AES");
    }

    private static void assertCorrupted(String reason, org.junit.jupiter.api.function.Executable read) {
        SegmentException failure = assertThrows(SegmentException.class, read);
        assertEquals(SegmentFailure.CORRUPTED, failure.failure());
        assertEquals(reason, failure.reason());
        assertEquals("CORRUPTED: " + reason, failure.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0237")
    void segmentsWrittenOneAfterTheOtherAreReadAndOpenedAtTheirPlaces() throws IOException {
        byte[] plain = "first chunk".getBytes(StandardCharsets.UTF_8);
        byte[] first = cipher.seal(key, STORAGE_KEY, 0, false, plain);
        byte[] mark = cipher.seal(key, STORAGE_KEY, 1, true, new byte[0]);
        Path file = work.resolve("segments");
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            SegmentFiles.write(channel, 0, first);
            SegmentFiles.write(channel, first.length, mark);
        }

        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            long end = channel.size();
            byte[] body = SegmentFiles.readSegment(channel, 0, end, plain.length);
            assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 0, false, body));
            assertEquals(plain.length, SegmentCipher.plainLength(body.length));
            assertArrayEquals(new byte[0], cipher.open(key, STORAGE_KEY, 1, true, SegmentFiles.readSegment(channel, first.length, end, MOST)));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0238")
    void aFileThatIsNotThereIsACorruptedFile() {
        SegmentException failure = assertThrows(SegmentException.class, () -> SegmentFiles.open(work.resolve("missing"), StandardOpenOption.READ).close());
        assertEquals(SegmentFailure.CORRUPTED, failure.failure());
        assertEquals("file-missing", failure.reason());
        assertEquals("CORRUPTED: file-missing", failure.getMessage());
        assertInstanceOf(NoSuchFileException.class, failure.getCause());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0239")
    void aFileThatEndsBeforeWhatIsAskedForIsShort() throws IOException {
        Path file = Files.write(work.resolve("short"), new byte[] {1, 2, 3});
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            assertArrayEquals(new byte[] {2, 3}, SegmentFiles.readFully(channel, 1, 2));
            assertCorrupted("file-short", () -> SegmentFiles.readFully(channel, 1, 3));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0240")
    void aSegmentThatCannotStartBeforeTheLimitIsOffTheBoundary() throws IOException {
        Path file = Files.write(work.resolve("boundary"), new byte[10]);
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            assertCorrupted("segment-boundary", () -> SegmentFiles.readSegment(channel, 7, 10, MOST));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0241")
    void aLengthThatNoSegmentOfThisFileCanHaveIsRefused() throws IOException {
        int smallest = SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES;
        // below the smallest segment, above the largest chunk, negative, and past the limit of the file
        for (int[] bad : new int[][] {{smallest - 1, 1000}, {smallest + MOST + 1, 1000}, {Integer.MAX_VALUE, 1000}, {-1, 1000}, {smallest, SegmentCipher.LENGTH_BYTES + smallest - 1}}) {
            byte[] bytes = ByteBuffer.allocate(200).putInt(bad[0]).array();
            Path file = Files.write(work.resolve("length"), bytes);
            try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
                assertCorrupted("segment-length", () -> SegmentFiles.readSegment(channel, 0, bad[1], MOST));
            }
        }
        Path file = Files.write(work.resolve("edge"), ByteBuffer.allocate(SegmentCipher.LENGTH_BYTES + smallest + MOST).putInt(smallest + MOST).array());
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            assertEquals(smallest + MOST, SegmentFiles.readSegment(channel, 0, channel.size(), MOST).length, "control: the largest segment that ends at the limit is read");
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0242")
    void aKeyTheCipherCannotUseIsACipherFailureAndNotACorruptedFile() {
        SecretKey wrongSize = new SecretKeySpec(new byte[5], "AES");
        byte[] body = new byte[SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES];

        for (SegmentException failure : Arrays.asList(assertThrows(SegmentException.class, () -> cipher.seal(wrongSize, STORAGE_KEY, 0, false, new byte[1])),
                assertThrows(SegmentException.class, () -> cipher.open(wrongSize, STORAGE_KEY, 0, false, body)))) {
            assertEquals(SegmentFailure.CIPHER_FAILED, failure.failure());
            assertNull(failure.reason());
            assertEquals("CIPHER_FAILED", failure.getMessage());
            assertInstanceOf(java.security.InvalidKeyException.class, failure.getCause());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0243")
    void readSegmentHandlesMaxPlainBytesAndLongMaxPositionWithoutOverflow() throws IOException {
        int smallest = SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES;
        byte[] segment = ByteBuffer.allocate(SegmentCipher.LENGTH_BYTES + smallest + 4).putInt(smallest + 4).array();
        Path file = Files.write(work.resolve("overflow-check"), segment);
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            assertEquals(smallest + 4, SegmentFiles.readSegment(channel, 0, channel.size(), Integer.MAX_VALUE).length);
            assertCorrupted("segment-boundary", () -> SegmentFiles.readSegment(channel, Long.MAX_VALUE - 1, Long.MAX_VALUE, MOST));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0244")
    void negativeArgumentsAreRefusedWithIllegalArgumentException() throws IOException {
        Path file = Files.write(work.resolve("neg"), new byte[16]);
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            assertThrows(IllegalArgumentException.class, () -> SegmentFiles.write(channel, -1, new byte[1]));
            assertThrows(IllegalArgumentException.class, () -> SegmentFiles.readFully(channel, -1, 1));
            assertThrows(IllegalArgumentException.class, () -> SegmentFiles.readFully(channel, 0, -1));
            assertThrows(IllegalArgumentException.class, () -> SegmentFiles.readSegment(channel, -1, 16, MOST));
            assertThrows(IllegalArgumentException.class, () -> SegmentFiles.readSegment(channel, 0, -1, MOST));
            assertThrows(IllegalArgumentException.class, () -> SegmentFiles.readSegment(channel, 0, 16, -1));
        }
    }
}
