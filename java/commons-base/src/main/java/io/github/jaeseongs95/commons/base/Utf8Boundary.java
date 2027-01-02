// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.BufferedOutputStream;
import java.io.Console;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * A program that speaks UTF-8 at every boundary it defines fixes here the places where the operating system would decide instead: what its standard streams write
 * ({@link #fixStandardStreams}, or {@link #on} where a person at a terminal reads them) and what another program wrote ({@link #decode}).
 */
public final class Utf8Boundary {
    /** The encoding of the system, in which the tools of Windows write their messages. */
    private static final Charset SYSTEM_ENCODING = Charset.forName(System.getProperty("native.encoding", StandardCharsets.UTF_8.name()));

    private Utf8Boundary() {
    }

    /**
     * The encoding of what a command writes for a person: the one of the terminal, and UTF-8 where the command runs without one, whatever default the JVM was given,
     * because its output is then read by another program or kept in a file.
     *
     * @param console the {@code System.console()} of the process, or {@code null} when it has none
     * @return the charset to write with
     */
    public static Charset consoleCharset(@Nullable Console console) {
        return console == null ? StandardCharsets.UTF_8 : console.charset();
    }

    /**
     * A stream that writes to another in the {@linkplain #consoleCharset encoding of the console} and flushes at each line.
     *
     * @param stream a standard stream of the process
     * @param console the {@code System.console()} of the process, or {@code null} when it has none
     * @return the stream to write text to
     * @throws NullPointerException when {@code stream} is {@code null}
     */
    public static PrintStream on(PrintStream stream, @Nullable Console console) {
        Objects.requireNonNull(stream, "stream");
        return new PrintStream(stream, true, consoleCharset(console));
    }

    /**
     * What another program wrote, as UTF-8, or in the encoding of the system when the bytes are no UTF-8. The bytes may end within a character, which is then left out.
     *
     * @param output the bytes
     * @return the text
     * @throws NullPointerException when {@code output} is {@code null}
     */
    public static String decode(byte[] output) {
        Objects.requireNonNull(output, "output");
        CharBuffer text = CharBuffer.allocate(output.length);
        boolean utf8 = !StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output), text, false).isError();
        return utf8 ? text.flip().toString() : SYSTEM_ENCODING.decode(ByteBuffer.wrap(output)).toString();
    }

    /**
     * The text of bytes that must be UTF-8, such as a settings file or a secret, where a replaced character would be written back or be a part of a password.
     *
     * @param bytes the bytes
     * @param cut whether the bytes are the start of a longer text, cut at a number of bytes: a character that the end cuts is then left out; otherwise it is refused like
     *        any other byte that is no UTF-8
     * @return the text, empty when the bytes are no UTF-8
     * @throws NullPointerException when {@code bytes} is {@code null}
     */
    public static Optional<String> strict(byte[] bytes, boolean cut) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
        CharBuffer text = CharBuffer.allocate(bytes.length);
        // While more input may follow, the decoder leaves the bytes of an unfinished character unread and reports no error for them.
        if (decoder.decode(ByteBuffer.wrap(bytes), text, !cut).isError()) {
            return Optional.empty();
        }
        return Optional.of(text.flip().toString());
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
