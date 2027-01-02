// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.function.Executable;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.FileModes;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.securefiles.OwnFiles;

/** What the tests of the store share: stores, blobs, keys and ways to damage a file. */
final class Stores {

    static final int MOST = 4096;
    static final String QUARANTINE = "orphans";

    private Stores() {
    }

    static SegmentStore.Options options(boolean mayCreateRoot) {
        return new SegmentStore.Options(QUARANTINE, MOST, 0, mayCreateRoot);
    }

    static OwnFiles files(Path near) throws IOException {
        return new OwnFiles(new FileProtection.Restricted(AccessPolicy.ownedBy(Files.getOwner(near), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING));
    }

    static SegmentStore store(Path work, Path root) throws IOException {
        return new SegmentStore(root, files(work), new SegmentCipher(new SecureRandom()), options(true));
    }

    static SegmentStore.Blob blob(String name) {
        return new SegmentStore.Blob(name.substring(0, 2), name, SegmentCipher.aadPrefix(name));
    }

    static SecretKey key(int start) {
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) (start + i);
        }
        return new SecretKeySpec(bytes, "AES");
    }

    static byte[] sha(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static byte[] body(int length, int seed) {
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            bytes[i] = (byte) (seed * 31 + i);
        }
        return bytes;
    }

    static byte[] joined(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) {
            length += part.length;
        }
        ByteBuffer all = ByteBuffer.allocate(length);
        for (byte[] part : parts) {
            all.put(part);
        }
        return all.array();
    }

    /** Appends the chunks and finishes the file; returns the plain bytes. */
    static byte[] write(SegmentStore store, SegmentStore.Blob blob, SecretKey key, byte[]... chunks) {
        long stored = 0;
        for (int i = 0; i < chunks.length; i++) {
            stored = store.append(blob, key, stored, i, chunks[i], sha(chunks[i]));
        }
        byte[] plain = joined(chunks);
        store.finish(blob, key, stored, chunks.length, plain.length, sha(plain));
        return plain;
    }

    static Path fileOf(Path root, SegmentStore.Blob blob) {
        return root.resolve(blob.folder()).resolve(blob.name());
    }

    /** The segments of a file, each with its length. */
    static List<byte[]> segments(byte[] file) {
        List<byte[]> segments = new ArrayList<>();
        ByteBuffer all = ByteBuffer.wrap(file);
        while (all.hasRemaining()) {
            byte[] segment = new byte[SegmentCipher.LENGTH_BYTES + all.getInt(all.position())];
            all.get(segment);
            segments.add(segment);
        }
        return segments;
    }

    /** The mark of a closed file: the owner may only read it, or where there are no POSIX permissions the read-only attribute is set. */
    static void assertReadOnly(Path file) throws IOException {
        PosixFileAttributeView posix = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (posix != null) {
            assertEquals(PosixFilePermissions.fromString(FileModes.PRIVATE_READ_ONLY), posix.readAttributes().permissions());
        } else {
            assertTrue(Files.readAttributes(file, DosFileAttributes.class).isReadOnly());
        }
    }

    static void replace(Path file, byte[] bytes) throws IOException {
        FileModes.makeWritable(file);
        Files.write(file, bytes);
    }

    /** Puts these bytes, and nothing else, behind the recorded ones. */
    static void leaveTail(Path file, long recorded, byte[] tail) throws IOException {
        FileModes.makeWritable(file);
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.truncate(recorded);
            assertEquals(tail.length, channel.write(ByteBuffer.wrap(tail), recorded));
        }
    }

    static void assertFails(SegmentStoreException.Reason reason, Executable call) {
        assertReason(reason, assertThrows(SegmentStoreException.class, call));
    }

    /** As {@link #assertFails}, for a test that looks further into the failure. */
    static SegmentStoreException failureOf(SegmentStoreException.Reason reason, Executable call) {
        SegmentStoreException failure = assertThrows(SegmentStoreException.class, call);
        assertReason(reason, failure);
        return failure;
    }

    private static void assertReason(SegmentStoreException.Reason reason, SegmentStoreException failure) {
        assertEquals(reason, failure.reason(), failure.getMessage());
    }
}
