// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;

import lombok.extern.slf4j.Slf4j;

/** The file primitives of segment-encrypted files: opening, whole writes and reads, one segment, and the read-only attribute of a closed file. */
@Slf4j
public final class SegmentFiles {
    private SegmentFiles() {
    }

    /** Opens the file; a file that is not there is {@link SegmentFailure#CORRUPTED}. */
    public static FileChannel open(Path file, StandardOpenOption... options) throws IOException {
        try {
            return FileChannel.open(file, options);
        } catch (NoSuchFileException missing) {
            LOG.debug("The file is not there. ({})", missing.getClass().getName());
            throw SegmentException.corrupted("file-missing");
        }
    }

    /** Writes all the bytes at the position. */
    public static void write(FileChannel channel, long position, byte[] bytes) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        long at = position;
        while (buffer.hasRemaining()) {
            at += channel.write(buffer, at);
        }
    }

    /** Reads exactly {@code length} bytes at the position; a file that ends before is {@link SegmentFailure#CORRUPTED}. */
    public static byte[] readFully(FileChannel channel, long position, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        long at = position;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, at);
            if (read < 0) {
                throw SegmentException.corrupted("file-short");
            }
            at += read;
        }
        return buffer.array();
    }

    /** Closes a file for good: nothing may write it. Whether it is closed is told by the caller's record and the end mark, never by this attribute (a process that runs as root writes anyway). */
    public static void makeReadOnly(Path file) throws IOException {
        PosixFileAttributeView posix = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (posix != null) {
            posix.setPermissions(PosixFilePermissions.fromString("r--------"));
            return;
        }
        DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class);
        if (dos != null) {
            dos.setReadOnly(true);
        }
    }

    /** Lets the owner write the file again. */
    public static void makeWritable(Path file) throws IOException {
        PosixFileAttributeView posix = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (posix != null) {
            posix.setPermissions(PosixFilePermissions.fromString("rw-------"));
            return;
        }
        DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class);
        if (dos != null) {
            dos.setReadOnly(false);
        }
    }

    /**
     * The body (without the length prefix) of the segment at the position, which must lie wholly before the limit.
     *
     * @param maxPlainBytes the most plain bytes a segment of this file holds, so a damaged length field cannot ask for more memory than that
     */
    public static byte[] readSegment(FileChannel channel, long position, long limit, int maxPlainBytes) throws IOException {
        if (position + SegmentCipher.LENGTH_BYTES > limit) {
            throw SegmentException.corrupted("segment-boundary");
        }
        int length = ByteBuffer.wrap(readFully(channel, position, SegmentCipher.LENGTH_BYTES)).getInt();
        // a segment holds at most one chunk, so a damaged length field cannot ask for more memory than that
        if (length < SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES || length > maxPlainBytes + SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES
                || position + SegmentCipher.LENGTH_BYTES + length > limit) {
            throw SegmentException.corrupted("segment-length");
        }
        return readFully(channel, position + SegmentCipher.LENGTH_BYTES, length);
    }
}
