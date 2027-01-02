// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.segmentstore;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Objects;

import io.github.jaeseongs95.commons.crypto.SegmentCipher;

/** The file primitives of segment-encrypted files: whole writes and reads and one segment. */
final class SegmentFiles {

    private SegmentFiles() {
    }

    /** Writes all bytes of {@code bytes} starting at {@code position}. */
    static void write(FileChannel channel, long position, byte[] bytes) throws IOException {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(bytes, "bytes");
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        long at = position;
        while (buffer.hasRemaining()) {
            at += channel.write(buffer, at);
        }
    }

    /** Reads exactly {@code length} bytes starting at {@code position}; a file that ends before is corrupted ({@code file-short}). */
    static byte[] readFully(FileChannel channel, long position, int length) throws IOException {
        Objects.requireNonNull(channel, "channel");
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must not be negative: " + length);
        }
        ByteBuffer buffer = ByteBuffer.allocate(length);
        long at = position;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, at);
            if (read < 0) {
                throw SegmentStoreException.corrupted("file-short");
            }
            at += read;
        }
        return buffer.array();
    }

    /**
     * The length that the segment at {@code position} gives itself, read from its four bytes only. The segment must lie wholly before {@code limit} and hold at most
     * {@code maxPlainBytes}, so that a damaged length field cannot ask for more memory than that.
     */
    static int readLength(FileChannel channel, long position, long limit, int maxPlainBytes) throws IOException {
        Objects.requireNonNull(channel, "channel");
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative: " + position);
        }
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative: " + limit);
        }
        if (maxPlainBytes < 0) {
            throw new IllegalArgumentException("maxPlainBytes must not be negative: " + maxPlainBytes);
        }
        if (position > limit || limit - position < SegmentCipher.LENGTH_BYTES) {
            throw SegmentStoreException.corrupted("segment-boundary");
        }
        int length = ByteBuffer.wrap(readFully(channel, position, SegmentCipher.LENGTH_BYTES)).getInt();
        long minLength = (long) SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES;
        long maxLength = (long) maxPlainBytes + minLength;
        long remaining = limit - position - SegmentCipher.LENGTH_BYTES;
        if (length < minLength || length > maxLength || length > remaining) {
            throw SegmentStoreException.corrupted("segment-length");
        }
        return length;
    }

    /** The body (without the length) of the segment at {@code position}, under the same conditions as {@link #readLength}. */
    static byte[] readSegment(FileChannel channel, long position, long limit, int maxPlainBytes) throws IOException {
        int length = readLength(channel, position, limit, maxPlainBytes);
        return readFully(channel, position + SegmentCipher.LENGTH_BYTES, length);
    }
}
