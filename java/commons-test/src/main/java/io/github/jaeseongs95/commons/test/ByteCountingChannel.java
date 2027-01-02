// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.util.Objects;
import java.util.concurrent.atomic.LongAdder;

/**
 * A channel of a file that adds up the bytes taken out of the file through it, for a test that says how much of a file may be read. Counted are the bytes each {@code read} returns,
 * the bytes {@code transferTo} says it moved and the size of each region that {@code map} gives (whether or not the mapping is read). Writing is passed on and not counted.
 * Closing it closes the channel it wraps.
 */
public final class ByteCountingChannel extends FileChannel {
    private final FileChannel inner;
    private final LongAdder read;

    /**
     * Counts what is read through {@code inner}.
     *
     * @param inner the channel that does the work
     * @param read what the bytes are added to; one adder may serve many channels
     */
    public ByteCountingChannel(FileChannel inner, LongAdder read) {
        this.inner = Objects.requireNonNull(inner, "inner");
        this.read = Objects.requireNonNull(read, "read");
    }

    private long counted(long bytes) {
        if (bytes > 0) {
            read.add(bytes);
        }
        return bytes;
    }

    @Override
    public int read(ByteBuffer target) throws IOException {
        int bytes = inner.read(target);
        counted(bytes);
        return bytes;
    }

    @Override
    public int read(ByteBuffer target, long position) throws IOException {
        int bytes = inner.read(target, position);
        counted(bytes);
        return bytes;
    }

    @Override
    public long read(ByteBuffer[] targets, int offset, int length) throws IOException {
        return counted(inner.read(targets, offset, length));
    }

    @Override
    public long transferTo(long position, long count, WritableByteChannel target) throws IOException {
        return counted(inner.transferTo(position, count, target));
    }

    @Override
    public MappedByteBuffer map(MapMode mode, long position, long size) throws IOException {
        MappedByteBuffer mapped = inner.map(mode, position, size);
        counted(size);
        return mapped;
    }

    @Override
    public MemorySegment map(MapMode mode, long offset, long size, Arena arena) throws IOException {
        MemorySegment mapped = inner.map(mode, offset, size, arena);
        counted(size);
        return mapped;
    }

    @Override
    public int write(ByteBuffer source) throws IOException {
        return inner.write(source);
    }

    @Override
    public long write(ByteBuffer[] sources, int offset, int length) throws IOException {
        return inner.write(sources, offset, length);
    }

    @Override
    public int write(ByteBuffer source, long position) throws IOException {
        return inner.write(source, position);
    }

    @Override
    public long transferFrom(ReadableByteChannel source, long position, long count) throws IOException {
        return inner.transferFrom(source, position, count);
    }

    @Override
    public long position() throws IOException {
        return inner.position();
    }

    @Override
    public FileChannel position(long newPosition) throws IOException {
        inner.position(newPosition);
        return this;
    }

    @Override
    public long size() throws IOException {
        return inner.size();
    }

    @Override
    public FileChannel truncate(long size) throws IOException {
        inner.truncate(size);
        return this;
    }

    @Override
    public void force(boolean metaData) throws IOException {
        inner.force(metaData);
    }

    @Override
    public FileLock lock(long position, long size, boolean shared) throws IOException {
        return inner.lock(position, size, shared);
    }

    @Override
    public FileLock tryLock(long position, long size, boolean shared) throws IOException {
        return inner.tryLock(position, size, shared);
    }

    @Override
    protected void implCloseChannel() throws IOException {
        inner.close();
    }
}
