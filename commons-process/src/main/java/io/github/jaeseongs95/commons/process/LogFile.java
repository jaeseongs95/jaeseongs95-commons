// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.SafeFailure;

/**
 * One log file of a program run: the bytes of one output stream, written as they are read, up to {@code limit} bytes. What comes after the limit is not written and the file is marked
 * truncated; the program is not stopped for it. A write operation that fails (the disk is full, the folder was removed) ends the writing the same way: the failure is logged once, the file is
 * marked truncated and the bytes read from then on are dropped, so a failing disk neither stops the program nor makes the reader wait.
 *
 * <p>Nothing is buffered here: a reader of the file (a tool that shows the output of a running program) sees every byte that was read from the pipe. Its one writer is the reader of
 * the pipe ({@link ProcessOutput}), which closes it when the stream ends.
 */
public final class LogFile implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(LogFile.class.getName());

    private final long limit;
    private @Nullable OutputStream out;
    private long written;
    private boolean truncated;

    private LogFile(long limit, OutputStream out) {
        this.limit = limit;
        this.out = out;
    }

    /**
     * Makes the file; it must not exist.
     *
     * @param path the new log file path
     * @param limit maximum number of bytes written to the file; must not be negative
     * @return the opened log file
     * @throws IOException when the file cannot be made
     * @throws NullPointerException when {@code path} is null
     * @throws IllegalArgumentException when {@code limit} is negative
     */
    public static LogFile create(Path path, long limit) throws IOException {
        Objects.requireNonNull(path, "path");
        if (limit < 0) {
            throw new IllegalArgumentException("Log file limit is not negative: " + limit);
        }
        return new LogFile(limit, Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
    }

    /**
     * Writes the first {@code length} bytes of {@code data}, or as many of them as the limit and the disk allow.
     *
     * @param data the buffer holding bytes to write
     * @param length number of bytes from the start of {@code data} to write; must be between 0 and {@code data.length} inclusive
     * @throws NullPointerException when {@code data} is null
     * @throws IllegalArgumentException when {@code length} is negative or exceeds {@code data.length}
     */
    public synchronized void write(byte[] data, int length) {
        Objects.requireNonNull(data, "data");
        if (length < 0 || length > data.length) {
            throw new IllegalArgumentException("Invalid write length " + length + " for buffer of size " + data.length);
        }
        if (length == 0) {
            return;
        }
        if (out == null) {
            truncated = true;
            return;
        }
        int take = (int) Math.min(limit - written, length);
        if (take > 0) {
            try {
                out.write(data, 0, take);
                written += take;
            } catch (IOException failed) {
                LOG.log(System.Logger.Level.WARNING, "The log file could not be written after " + written + " bytes; the rest of the output is not logged.", SafeFailure.capture(failed));
                closeStream();
                truncated = true;
                return;
            }
        }
        if (take < length) {
            truncated = true;
        }
    }

    /**
     * Whether some of what was read is not in the file.
     *
     * @return {@code true} if bytes were dropped due to the limit or an I/O error
     */
    public synchronized boolean truncated() {
        return truncated;
    }

    /** Closes the underlying file stream if still open. */
    @Override
    public synchronized void close() {
        closeStream();
    }

    private void closeStream() {
        if (out == null) {
            return;
        }
        try {
            out.close();
        } catch (IOException failed) {
            LOG.log(System.Logger.Level.WARNING, "The log file could not be closed.", SafeFailure.capture(failed));
            truncated = true;
        } finally {
            out = null;
        }
    }
}
