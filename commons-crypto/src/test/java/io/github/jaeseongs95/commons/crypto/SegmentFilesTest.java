// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Segments on disk: what is read back, and how a cut or damaged file is told before memory is asked for it. */
class SegmentFilesTest {
    private static final String STORAGE_KEY = "storage-key";
    private static final int MOST = 64;

    @TempDir
    Path work;

    private final SecureRandom random = new SecureRandom();
    private final SegmentCipher cipher = new SegmentCipher(random);
    private final byte[] key = new byte[32];

    private static void assertCorrupted(String reason, org.junit.jupiter.api.function.Executable read) {
        SegmentException failure = assertThrows(SegmentException.class, read);
        assertEquals(SegmentFailure.CORRUPTED, failure.failure());
        assertEquals(reason, failure.reason());
        assertEquals("CORRUPTED: " + reason, failure.getMessage());
    }

    @Test
    void segmentsWrittenOneAfterTheOtherAreReadAndOpenedAtTheirPlaces() throws IOException {
        random.nextBytes(key);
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
    void aFileThatIsNotThereIsACorruptedFile() {
        SegmentException failure = assertThrows(SegmentException.class, () -> SegmentFiles.open(work.resolve("missing"), StandardOpenOption.READ).close());
        assertEquals(SegmentFailure.CORRUPTED, failure.failure());
        assertEquals("file-missing", failure.reason());
        assertEquals("CORRUPTED: file-missing", failure.getMessage());
        assertInstanceOf(NoSuchFileException.class, failure.getCause());
    }

    @Test
    void aFileThatEndsBeforeWhatIsAskedForIsShort() throws IOException {
        Path file = Files.write(work.resolve("short"), new byte[] {1, 2, 3});
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            assertArrayEquals(new byte[] {2, 3}, SegmentFiles.readFully(channel, 1, 2));
            assertCorrupted("file-short", () -> SegmentFiles.readFully(channel, 1, 3));
        }
    }

    @Test
    void aSegmentThatCannotStartBeforeTheLimitIsOffTheBoundary() throws IOException {
        Path file = Files.write(work.resolve("boundary"), new byte[10]);
        try (FileChannel channel = SegmentFiles.open(file, StandardOpenOption.READ)) {
            assertCorrupted("segment-boundary", () -> SegmentFiles.readSegment(channel, 7, 10, MOST));
        }
    }

    @Test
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
    void aKeyTheCipherCannotUseIsACipherFailureAndNotACorruptedFile() {
        byte[] wrongSize = new byte[5];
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
    void aClosedFileLosesItsWriteBitsWhereTheStoreHasPermissionsAndGetsThemBack() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").build())) {
            Path file = Files.createFile(fs.getPath("/segments"));

            SegmentFiles.makeReadOnly(file);
            assertEquals("r--------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
            SegmentFiles.makeWritable(file);
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        }
    }

    @Test
    void aClosedFileIsMarkedReadOnlyWhereTheStoreHasThatAttributeInstead() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.windows().toBuilder().setAttributeViews("basic", "owner", "dos").build())) {
            Path file = Files.createFile(fs.getPath("C:\\segments"));
            DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class);

            SegmentFiles.makeReadOnly(file);
            assertTrue(dos.readAttributes().isReadOnly());
            SegmentFiles.makeWritable(file);
            assertFalse(dos.readAttributes().isReadOnly());
        }
    }

    @Test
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

    @Test
    void makeReadOnlyAndMakeWritableRefuseSymbolicLinksDirectoriesAndUnsupportedStores() throws IOException {
        try (FileSystem posixFs = Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").build())) {
            Path target = Files.createFile(posixFs.getPath("/target"));
            Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("rw-r--r--"));
            Path link = Files.createSymbolicLink(posixFs.getPath("/link"), target);
            Path dir = Files.createDirectory(posixFs.getPath("/dir"));

            assertThrows(IOException.class, () -> SegmentFiles.makeReadOnly(link));
            assertThrows(IOException.class, () -> SegmentFiles.makeWritable(link));
            assertEquals("rw-r--r--", PosixFilePermissions.toString(Files.getPosixFilePermissions(target)), "symlink target permissions must not be changed");

            assertThrows(IOException.class, () -> SegmentFiles.makeReadOnly(dir));
            assertThrows(IOException.class, () -> SegmentFiles.makeWritable(dir));
        }
        try (FileSystem basicOnly = Jimfs.newFileSystem(Configuration.unix())) {
            Path file = Files.createFile(basicOnly.getPath("/plain"));
            assertThrows(IOException.class, () -> SegmentFiles.makeReadOnly(file));
            assertThrows(IOException.class, () -> SegmentFiles.makeWritable(file));
        }
    }
}
