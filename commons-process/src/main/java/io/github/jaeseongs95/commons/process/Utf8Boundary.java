// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * A program that speaks UTF-8 at every boundary it defines fixes here the one place where the operating system would decide instead.
 */
public final class Utf8Boundary {
    private Utf8Boundary() {
    }

    /**
     * Makes {@code System.out} and {@code System.err} UTF-8. Flushes any bytes buffered in the previous standard streams before replacing them.
     * The JVM otherwise encodes them in the system code page when they are a pipe or a file (CP949 on a Korean Windows), and a caller reading them as UTF-8 gets replacement characters.
     * Every {@code main} calls this first.
     *
     * @return the newly installed UTF-8 standard output and error streams
     */
    public static Streams fixStandardStreams() {
        System.out.flush();
        System.err.flush();
        Streams streams = new Streams(utf8(FileDescriptor.out), utf8(FileDescriptor.err));
        System.setOut(streams.out());
        System.setErr(streams.err());
        return streams;
    }

    /**
     * The two UTF-8 streams {@link #fixStandardStreams} installed: a program that writes its result to the process's output takes them from here, and does not read the global streams.
     *
     * @param out the UTF-8 standard output stream
     * @param err the UTF-8 standard error stream
     */
    public record Streams(PrintStream out, PrintStream err) {
    }

    private static PrintStream utf8(FileDescriptor descriptor) {
        return new PrintStream(new BufferedOutputStream(new FileOutputStream(descriptor), 8192), true, StandardCharsets.UTF_8);
    }
}
