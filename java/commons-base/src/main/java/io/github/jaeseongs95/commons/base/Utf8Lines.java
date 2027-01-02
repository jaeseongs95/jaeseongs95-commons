// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.nio.charset.CharacterCodingException;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * The lines of a UTF-8 text, such as a file of one record per line, each bounded to a number of bytes and read strictly: a line that is too long or is no UTF-8 is refused
 * and never shortened or repaired. A line ends as {@link LineInput#readLine} says; a byte order mark at the start of the first line is no part of it. The stream is buffered
 * here and not closed.
 */
public final class Utf8Lines {

    /** Why a line was refused. */
    public enum Reason {
        /** The line holds more bytes than the limit. */
        TOO_LONG,
        /** The bytes of the line are no UTF-8. */
        BAD_ENCODING
    }

    /** A line that was refused. The message holds nothing of it. The reader stands within the text and is not to be used again. */
    public static final class LineRefusedException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;

        private final Reason reason;
        private final long line;

        private LineRefusedException(Reason reason, long line, IOException cause) {
            super("Line " + line + " is refused: " + reason, cause);
            this.reason = reason;
            this.line = line;
        }

        /**
         * Why the line was refused.
         *
         * @return the reason
         */
        public Reason reason() {
            return reason;
        }

        /**
         * The number of the line, the first one being 1.
         *
         * @return the number
         */
        public long line() {
            return line;
        }
    }

    private final InputStream in;
    private final int maxLineBytes;
    private long number;
    private boolean ended;

    /**
     * A reader of the lines of a stream.
     *
     * @param in the stream
     * @param maxLineBytes the most bytes a line may hold, its line end and a byte order mark not counted, from 0 to {@code Integer.MAX_VALUE - 9}
     * @throws NullPointerException when {@code in} is {@code null}
     * @throws IllegalArgumentException when {@code maxLineBytes} is out of range
     */
    public Utf8Lines(InputStream in, int maxLineBytes) {
        LineInput.requireLimit(maxLineBytes);
        // LineInput takes one byte at a time, which a file stream would ask the system for
        this.in = new BufferedInputStream(Objects.requireNonNull(in, "in"));
        this.maxLineBytes = maxLineBytes;
    }

    /**
     * The next line.
     *
     * @return the line without its end, empty for an empty line, or {@code null} after the last one
     * @throws LineRefusedException when the line is too long or no UTF-8
     * @throws IOException when the stream fails
     */
    public @Nullable String next() throws IOException {
        if (ended) {
            return null;
        }
        try {
            byte[] line = LineInput.readLine(in, maxLineBytes, number == 0 ? LineInput.Bom.SKIP : LineInput.Bom.KEEP);
            if (line == null) {
                ended = true;
                return null;
            }
            number++;
            return new String(LineInput.utf8(line));
        } catch (LineInput.LineTooLongException tooLong) {
            throw new LineRefusedException(Reason.TOO_LONG, number + 1, tooLong);
        } catch (CharacterCodingException malformed) {
            throw new LineRefusedException(Reason.BAD_ENCODING, number, malformed);
        }
    }

    /**
     * The number of the line that {@link #next} returned last, the first one being 1.
     *
     * @return the number, 0 before the first line
     */
    public long number() {
        return number;
    }
}
