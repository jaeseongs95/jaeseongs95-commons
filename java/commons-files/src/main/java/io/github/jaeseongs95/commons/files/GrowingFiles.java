// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Copies of a file that another writer may still hold open: as many bytes as the file has when the copy starts, and never more than a limit of the caller, so that a writer
 * that goes on cannot make the copy go on.
 */
public final class GrowingFiles {

    private static final int BUFFER_BYTES = 64 * 1024;

    private GrowingFiles() {
    }

    /**
     * Copies {@code from} into the new file {@code copy} as {@link #copyAsItStands} does. The file is left only when it is the whole of it.
     *
     * @param from the open file, read from its current position, which is its start
     * @param copy the new file, which must not be there
     * @param maxBytes the largest file that is copied
     * @return whether {@code copy} is there and holds the file
     * @throws IOException when reading or writing fails; no file is left then
     */
    public static boolean keepWhole(SeekableByteChannel from, Path copy, long maxBytes) throws IOException {
        OutputStream to = Files.newOutputStream(copy, StandardOpenOption.CREATE_NEW);
        boolean whole = false;
        try {
            try (to) {
                if (!copyAsItStands(from, to, maxBytes)) {
                    return false;
                }
            }
            whole = true;
            return true;
        } finally {
            if (!whole) {
                Files.deleteIfExists(copy);
            }
        }
    }

    /**
     * Copies as many bytes as {@code from} has when asked once. A file of more than {@code maxBytes} is not copied at all.
     *
     * @param from the open file, read from its current position, which is its start
     * @param to where the bytes go; it is not closed
     * @param maxBytes the largest file that is copied
     * @return whether the file had just these bytes; not when it has more than {@code maxBytes}, ended before them or grew meanwhile
     * @throws IllegalArgumentException when {@code maxBytes} is negative
     * @throws IOException when reading or writing fails
     */
    public static boolean copyAsItStands(SeekableByteChannel from, OutputStream to, long maxBytes) throws IOException {
        Objects.requireNonNull(to, "to");
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative");
        }
        long size = from.size();
        if (size > maxBytes) {
            return false;
        }
        ByteBuffer buffer = ByteBuffer.allocate(BUFFER_BYTES);
        long left = size;
        while (left > 0) {
            buffer.clear().limit((int) Math.min(buffer.capacity(), left));
            int read = from.read(buffer);
            if (read < 0) {
                return false;
            }
            left -= read;
            to.write(buffer.array(), 0, read);
        }
        return from.read(buffer.clear()) <= 0 && from.size() == size;
    }
}
