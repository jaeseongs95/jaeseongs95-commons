// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.LongAdder;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

/** The counting channel adds up what leaves the file, by whatever way it is taken. */
@VeridgerKind("UNIT")
class ByteCountingChannelTest {
    @TempDir
    Path work;

    // TODO-CASE Every way of taking bytes out of a file is counted, and writing is not.
    @Test
    void everyReadTransferAndMappingIsCounted() throws IOException {
        Path file = Files.writeString(work.resolve("ten"), "0123456789");
        LongAdder read = new LongAdder();
        ByteArrayOutputStream sink = new ByteArrayOutputStream();

        try (FileChannel channel = new ByteCountingChannel(FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE), read)) {
            assertEquals(2, channel.read(ByteBuffer.allocate(2)));
            assertEquals(3, channel.read(ByteBuffer.allocate(3), 0));
            assertEquals(3, channel.read(new ByteBuffer[] {ByteBuffer.allocate(1), ByteBuffer.allocate(2)}));
            assertEquals(8, read.sum(), "the three reads");
            assertEquals(4, channel.transferTo(0, 4, Channels.newChannel(sink)));
            assertEquals("0123", sink.toString(StandardCharsets.US_ASCII));
            try (Arena arena = Arena.ofConfined()) {
                assertEquals(5, channel.map(FileChannel.MapMode.READ_ONLY, 0, 5, arena).byteSize());
            }
            assertEquals(8 + 4 + 5, read.sum());
            assertEquals(1, channel.write(ByteBuffer.wrap(new byte[] {'x'}), 0));
            assertEquals(8 + 4 + 5, read.sum(), "writing is not reading");
            channel.position(10);
            assertEquals(-1, channel.read(ByteBuffer.allocate(1)), "the end of the file");
            assertEquals(8 + 4 + 5, read.sum(), "the end is no byte");
        }
    }

    // TODO-CASE A region mapped as a buffer is counted with its size.
    @Test
    void aMappedBufferIsCounted() throws IOException {
        LongAdder read = new LongAdder();
        // A file of the Java installation: it is only read and never removed, so a mapping that the collector has not yet released is in nobody's way.
        Path file = Path.of(System.getProperty("java.home"), "release");

        try (FileChannel channel = new ByteCountingChannel(FileChannel.open(file, StandardOpenOption.READ), read)) {
            assertEquals(5, channel.map(FileChannel.MapMode.READ_ONLY, 0, 5).remaining());
        }

        assertEquals(5, read.sum());
    }

    // TODO-CASE Closing the counting channel closes the channel it counts.
    @Test
    void closingClosesTheInnerChannel() throws IOException {
        FileChannel inner = FileChannel.open(Files.createFile(work.resolve("empty")), StandardOpenOption.READ);

        new ByteCountingChannel(inner, new LongAdder()).close();

        assertFalse(inner.isOpen());
    }
}
