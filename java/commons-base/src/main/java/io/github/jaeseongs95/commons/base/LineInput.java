// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * One line of a stream, such as a secret or an answer that a person or another program writes to the standard input. The line is read byte by byte and no further, so that
 * the next line stays in the stream for the next reader. Every buffer this class makes for itself is cleared before it is let go.
 */
public final class LineInput {
    private static final int LARGEST_LIMIT = Integer.MAX_VALUE - 9;

    private LineInput() {
    }

    /** What is done with a UTF-8 byte order mark at the start of the line. */
    public enum Bom {
        /** The three bytes stay in the line and count against the limit. */
        KEEP,
        /** The three bytes are left out of the line and do not count against the limit. */
        SKIP
    }

    /** A line longer than the limit of the caller. The message holds no byte of the line; the stream stands within the line. */
    public static final class LineTooLongException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        private LineTooLongException(int maxBytes) {
            super("The line is longer than " + maxBytes + " bytes");
        }
    }

    /**
     * Reads the next line. A LF ends the line and is consumed; it and a CR before it are not part of the line. A last line without a LF is a line too, and a CR at its
     * end is left out as well.
     *
     * @param in the stream, which is not closed
     * @param maxBytes the most bytes the line may hold, its line end not counted, from 0 to {@code Integer.MAX_VALUE - 9}
     * @param bom what is done with a byte order mark at the start of the line
     * @return the bytes of the line, which the caller clears, empty for an empty line, or {@code null} when the stream ended before any byte
     * @throws IllegalArgumentException when {@code maxBytes} is out of range
     * @throws LineTooLongException when the line is longer than {@code maxBytes}
     * @throws IOException when the stream fails
     */
    public static byte @Nullable [] readLine(InputStream in, int maxBytes, Bom bom) throws IOException {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(bom, "bom");
        requireLimit(maxBytes);
        int next = in.read();
        if (next < 0) {
            return null;
        }
        Line line = new Line(maxBytes);
        try {
            if (bom == Bom.SKIP) {
                byte[] mark = "\uFEFF".getBytes(StandardCharsets.UTF_8);
                int matched = 0;
                while (matched < mark.length && next == Byte.toUnsignedInt(mark[matched])) {
                    matched++;
                    next = in.read();
                }
                // The start of a mark that does not go on is text of the line.
                for (int i = 0; matched < mark.length && i < matched; i++) {
                    line.add(mark[i]);
                }
            }
            while (next >= 0 && next != '\n') {
                line.add((byte) next);
                next = in.read();
            }
            return line.text();
        } finally {
            Arrays.fill(line.bytes, (byte) 0);
        }
    }

    /**
     * The characters of a line, read as strict UTF-8: a secret as a {@code char[]} that can be cleared, where a {@code String} could not.
     *
     * @param line the bytes, which this method clears, also when it refuses them
     * @return the characters, which the caller clears
     * @throws CharacterCodingException when the bytes are no UTF-8
     */
    public static char[] utf8(byte[] line) throws CharacterCodingException {
        Objects.requireNonNull(line, "line");
        // One byte of UTF-8 gives at most one char.
        CharBuffer characters = CharBuffer.allocate(line.length);
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
            CoderResult result = decoder.decode(ByteBuffer.wrap(line), characters, true);
            if (result.isUnderflow()) {
                result = decoder.flush(characters);
            }
            if (!result.isUnderflow()) {
                result.throwException();
            }
            return Arrays.copyOf(characters.array(), characters.position());
        } finally {
            Arrays.fill(characters.array(), '\0');
            Arrays.fill(line, (byte) 0);
        }
    }

    static void requireLimit(int maxBytes) {
        if (maxBytes < 0 || maxBytes > LARGEST_LIMIT) {
            throw new IllegalArgumentException("maxBytes must be from 0 to " + LARGEST_LIMIT + ": " + maxBytes);
        }
    }

    /** The bytes of the line so far. It grows with what arrives, so that a large limit costs nothing for a short line. */
    private static final class Line {
        private final int maxBytes;
        private byte[] bytes;
        private int length;

        Line(int maxBytes) {
            this.maxBytes = maxBytes;
            this.bytes = new byte[Math.min(maxBytes + 1, 64)];
        }

        void add(byte next) throws LineTooLongException {
            // One byte above the limit is taken only when it is the CR of the line end.
            if (length > maxBytes || length == maxBytes && next != '\r') {
                throw new LineTooLongException(maxBytes);
            }
            if (length == bytes.length) {
                byte[] larger = Arrays.copyOf(bytes, (int) Math.min(2L * length, maxBytes + 1L));
                Arrays.fill(bytes, (byte) 0);
                bytes = larger;
            }
            bytes[length++] = next;
        }

        byte[] text() {
            boolean carriageReturn = length > 0 && bytes[length - 1] == '\r';
            return Arrays.copyOf(bytes, carriageReturn ? length - 1 : length);
        }
    }
}
