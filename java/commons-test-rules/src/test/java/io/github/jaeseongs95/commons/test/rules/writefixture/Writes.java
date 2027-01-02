// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules.writefixture;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.junit.jupiter.api.function.ThrowingConsumer;
import org.springframework.transaction.annotation.Transactional;

/** Transactions that open a file to write, each in one way, and one that writes to memory only. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Writes {

    public static class ByByteChannel implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) throws IOException {
            try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.WRITE)) {
                channel.truncate(0);
            }
        }
    }

    public static class ByFileChannel implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) throws IOException {
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
                channel.truncate(0);
            }
        }
    }

    public static class ByAsynchronousChannel implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) throws IOException {
            try (AsynchronousFileChannel channel = AsynchronousFileChannel.open(file, StandardOpenOption.WRITE)) {
                channel.truncate(0);
            }
        }
    }

    public static class ByRandomAccess implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) throws IOException {
            try (RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
                out.setLength(0);
            }
        }
    }

    public static class ByPrintWriter implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) throws IOException {
            try (PrintWriter out = new PrintWriter(file.toString(), StandardCharsets.UTF_8)) {
                out.print("x");
            }
        }
    }

    public static class ByPrintStream implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) throws IOException {
            try (PrintStream out = new PrintStream(file.toFile(), StandardCharsets.UTF_8)) {
                out.print("x");
            }
        }
    }

    public static class IntoMemory implements ThrowingConsumer<Path> {
        @Override
        @Transactional
        public void accept(Path file) {
            try (PrintWriter text = new PrintWriter(new StringWriter());
                    PrintStream bytes = new PrintStream(new ByteArrayOutputStream(), false, StandardCharsets.UTF_8)) {
                text.print(file);
                bytes.print(file);
            }
        }
    }
}
