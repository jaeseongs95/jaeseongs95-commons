// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Objects;

import lombok.extern.slf4j.Slf4j;

/** The file primitives of segment-encrypted files: opening, whole writes and reads, one segment, and the read-only attribute of a closed file. */
@Slf4j
public final class SegmentFiles {
    private SegmentFiles() {
    }

    /**
     * Opens the segment file; a missing file is reported as {@link SegmentFailure#CORRUPTED}.
     *
     * @param file the path to open
     * @param options the open options
     * @return the opened {@link FileChannel}
     * @throws NullPointerException when {@code file} or {@code options} is {@code null}
     * @throws SegmentException with {@link SegmentFailure#CORRUPTED} ({@code file-missing}) when {@code file} does not exist
     * @throws IOException when opening fails for another I/O reason
     */
    public static FileChannel open(Path file, StandardOpenOption... options) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(options, "options");
        try {
            return FileChannel.open(file, options);
        } catch (NoSuchFileException missing) {
            LOG.debug("The file is not there. ({})", missing.getClass().getName());
            throw SegmentException.corrupted("file-missing", missing);
        }
    }

    /**
     * Writes all bytes starting at {@code position}.
     *
     * @param channel the channel to write to
     * @param position the non-negative starting file offset
     * @param bytes the bytes to write
     * @throws NullPointerException when {@code channel} or {@code bytes} is {@code null}
     * @throws IllegalArgumentException when {@code position} is negative
     * @throws IOException when writing fails
     */
    public static void write(FileChannel channel, long position, byte[] bytes) throws IOException {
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

    /**
     * Reads exactly {@code length} bytes starting at {@code position}; a file that ends before is {@link SegmentFailure#CORRUPTED}.
     *
     * @param channel the channel to read from
     * @param position the non-negative starting file offset
     * @param length the non-negative number of bytes to read
     * @return the exact {@code length} bytes read
     * @throws NullPointerException when {@code channel} is {@code null}
     * @throws IllegalArgumentException when {@code position} or {@code length} is negative
     * @throws SegmentException with {@link SegmentFailure#CORRUPTED} ({@code file-short}) on premature EOF
     * @throws IOException when reading fails
     */
    public static byte[] readFully(FileChannel channel, long position, int length) throws IOException {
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
                throw SegmentException.corrupted("file-short");
            }
            at += read;
        }
        return buffer.array();
    }

    /**
     * Marks a regular segment file read-only without following links. Whether it is closed is told by the caller's record and the end mark, never by this attribute
     * (a process that runs as root writes anyway).
     *
     * @param file the regular file to mark read-only
     * @throws NullPointerException when {@code file} is {@code null}
     * @throws IOException when {@code file} is a link, reparse point, or non-regular file, when neither POSIX nor DOS views are supported, or when updating attributes fails
     */
    public static void makeReadOnly(Path file) throws IOException {
        requireRegularFile(file);
        FileStore store = Files.getFileStore(file);
        if (store.supportsFileAttributeView(PosixFileAttributeView.class)) {
            PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) {
                throw new IOException("POSIX file attribute view is unavailable: " + file);
            }
            view.setPermissions(PosixFilePermissions.fromString("r--------"));
            return;
        }
        if (store.supportsFileAttributeView(DosFileAttributeView.class)) {
            DosFileAttributeView view = Files.getFileAttributeView(file, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) {
                throw new IOException("DOS file attribute view is unavailable: " + file);
            }
            view.setReadOnly(true);
            return;
        }
        throw new IOException("File store supports neither POSIX nor DOS read-only attributes: " + file);
    }

    /**
     * Marks a regular segment file writable for its owner again without following links.
     *
     * @param file the regular file to make writable
     * @throws NullPointerException when {@code file} is {@code null}
     * @throws IOException when {@code file} is a link, reparse point, or non-regular file, when neither POSIX nor DOS views are supported, or when updating attributes fails
     */
    public static void makeWritable(Path file) throws IOException {
        requireRegularFile(file);
        FileStore store = Files.getFileStore(file);
        if (store.supportsFileAttributeView(PosixFileAttributeView.class)) {
            PosixFileAttributeView view = Files.getFileAttributeView(file, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) {
                throw new IOException("POSIX file attribute view is unavailable: " + file);
            }
            view.setPermissions(PosixFilePermissions.fromString("rw-------"));
            return;
        }
        if (store.supportsFileAttributeView(DosFileAttributeView.class)) {
            DosFileAttributeView view = Files.getFileAttributeView(file, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (view == null) {
                throw new IOException("DOS file attribute view is unavailable: " + file);
            }
            view.setReadOnly(false);
            return;
        }
        throw new IOException("File store supports neither POSIX nor DOS read-only attributes: " + file);
    }

    private static void requireRegularFile(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || attributes.isOther() || !attributes.isRegularFile()) {
            throw new IOException("Segment file must be a plain regular file: " + file);
        }
    }

    /**
     * Reads the body (without the 4-byte length prefix) of the segment at {@code position}, which must lie wholly before {@code limit}.
     *
     * @param channel the channel to read from
     * @param position the non-negative starting offset of the segment length prefix
     * @param limit the non-negative exclusive end offset of the segment stream
     * @param maxPlainBytes the most plain bytes a segment of this file holds, so a damaged length field cannot ask for more memory than that
     * @return the segment body bytes ({@code iv || ciphertext || tag})
     * @throws NullPointerException when {@code channel} is {@code null}
     * @throws IllegalArgumentException when {@code position}, {@code limit}, or {@code maxPlainBytes} is negative
     * @throws SegmentException with {@link SegmentFailure#CORRUPTED} when the segment boundary, length, or EOF is invalid
     * @throws IOException when reading fails
     */
    public static byte[] readSegment(FileChannel channel, long position, long limit, int maxPlainBytes) throws IOException {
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
            throw SegmentException.corrupted("segment-boundary");
        }
        int length = ByteBuffer.wrap(readFully(channel, position, SegmentCipher.LENGTH_BYTES)).getInt();
        long minLength = (long) SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES;
        long maxLength = (long) maxPlainBytes + minLength;
        long remaining = limit - position - SegmentCipher.LENGTH_BYTES;
        // a segment holds at most one chunk, so a damaged length field cannot ask for more memory than that
        if (length < minLength || length > maxLength || length > remaining) {
            throw SegmentException.corrupted("segment-length");
        }
        return readFully(channel, position + SegmentCipher.LENGTH_BYTES, length);
    }
}
