// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * The messages of an answer that is either a stream of server-sent events or one body, which is then read as one event with nothing but its data. What comes after the last blank
 * line of a stream is no event.
 *
 * <p>One event, and the body of an answer that is no stream, holds at most the number of bytes the caller gives, so an answer that is too large ends with a
 * {@link TooLargeException} instead of filling the memory. Of the lines of an event only its data, its {@code event}, {@code id} and {@code retry} lines and its last comment are
 * kept: other comments and lines are counted and thrown away as they are read. A reader holds the place in the stream and is used by one thread.
 */
public final class ServerSentEvents {

    private static final String DATA = "data";
    /** The fields besides the data that mean something in a stream of events; of each the last line counts. */
    private static final List<String> KEPT = List.of("event", "id", "retry");

    private final InputStream in;
    private final boolean events;
    private final int maxBytes;
    /** The bytes of the current event that have been read. */
    private long size;
    /** Whether the last line ended with a carriage return: a line feed that follows it belongs to that end. */
    private boolean afterReturn;

    /**
     * Reads the messages of a body.
     *
     * @param body the body; it is not closed here
     * @param events whether the body is a stream of events; otherwise all of it is one message
     * @param maxBytes the most bytes of one event, its lines and their ends together without the blank line that ends it, or of a body that is no stream
     * @throws IllegalArgumentException when {@code maxBytes} is negative or {@link Integer#MAX_VALUE}
     */
    public ServerSentEvents(InputStream body, boolean events, int maxBytes) {
        Objects.requireNonNull(body, "body");
        if (maxBytes < 0 || maxBytes == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("maxBytes must be from 0 to " + (Integer.MAX_VALUE - 1) + ": " + maxBytes);
        }
        this.in = new BufferedInputStream(body);
        this.events = events;
        this.maxBytes = maxBytes;
    }

    /**
     * One event.
     *
     * @param comment its last comment line with the colon, which a server sends to keep the stream alive, or {@code null}
     * @param fields its {@code event}, {@code id} and {@code retry} lines as they came
     * @param data its data, the lines joined with a line feed; empty when it has none
     * @param framed whether it came in a stream of events
     */
    public record Event(@Nullable String comment, List<String> fields, String data, boolean framed) {

        /**
         * Copies the fields.
         *
         * @throws NullPointerException when {@code fields} or {@code data} is {@code null}
         */
        public Event {
            fields = List.copyOf(fields);
            Objects.requireNonNull(data, "data");
        }

        /**
         * The same event with other data.
         *
         * @param other the data
         * @return the event
         */
        public Event withData(String other) {
            return new Event(comment, fields, other, framed);
        }

        /**
         * The event as it is sent: framed with its blank line when it came in a stream, and the data alone otherwise.
         *
         * @return the bytes
         */
        public byte[] bytes() {
            if (!framed) {
                return data.getBytes(StandardCharsets.UTF_8);
            }
            StringBuilder text = new StringBuilder();
            if (comment != null) {
                text.append(comment).append('\n');
            }
            for (String field : fields) {
                text.append(field).append('\n');
            }
            if (!data.isEmpty()) {
                for (String line : data.split("\r\n|\r|\n", -1)) {
                    text.append(DATA).append(": ").append(line).append('\n');
                }
            }
            return text.append('\n').toString().getBytes(StandardCharsets.UTF_8);
        }
    }

    /** An event, or a body that is no stream, that is larger than the caller takes. */
    public static final class TooLargeException extends IOException {
        @Serial
        private static final long serialVersionUID = 1L;
        /** The most bytes that were taken. */
        private final int maxBytes;

        private TooLargeException(int maxBytes) {
            super("A message of the answer holds more than " + maxBytes + " bytes");
            this.maxBytes = maxBytes;
        }

        /**
         * The limit that was passed.
         *
         * @return the most bytes that were taken
         */
        public int maxBytes() {
            return maxBytes;
        }
    }

    /**
     * The next event.
     *
     * @return the event, or {@code null} at the end
     * @throws TooLargeException when it is larger than the limit
     * @throws IOException when the body cannot be read
     */
    public @Nullable Event next() throws IOException {
        if (!events) {
            byte[] body = in.readNBytes(maxBytes + 1);
            requireWithin(body.length);
            return body.length == 0 ? null : new Event(null, List.of(), new String(body, StandardCharsets.UTF_8), false);
        }
        Map<String, String> fields = new LinkedHashMap<>();
        StringBuilder data = new StringBuilder();
        boolean hasData = false;
        String comment = null;
        size = 0;
        for (Line line = line(); line != null; line = line()) {
            String text = line.text();
            if (text == null) {
                return new Event(comment, List.copyOf(fields.values()), data.toString(), true);
            }
            if (text.startsWith(":")) {
                comment = text;
                continue;
            }
            int colon = text.indexOf(':');
            String name = colon < 0 ? text : text.substring(0, colon);
            if (DATA.equals(name)) {
                if (hasData) {
                    data.append('\n');
                }
                hasData = true;
                if (colon >= 0) {
                    // one space after the colon belongs to the field name, every further one to the data
                    data.append(text, text.startsWith(" ", colon + 1) ? colon + 2 : colon + 1, text.length());
                }
            } else if (KEPT.contains(name)) {
                fields.put(name, text);
            }
        }
        return null;
    }

    /** One line of a stream: its text, or null for an empty line. */
    private record Line(@Nullable String text) {
    }

    /**
     * The next line of a stream without its end (a line feed, a carriage return, or both), or null at the end. The line feed after a carriage return is skipped when it is read,
     * so that an event is given out without waiting for the byte after its blank line.
     */
    private @Nullable Line line() throws IOException {
        int next = in.read();
        if (afterReturn && next == '\n') {
            if (size > 0) {
                count();
            }
            next = in.read();
        }
        afterReturn = false;
        if (next < 0) {
            return null;
        }
        if (next == '\n' || next == '\r') {
            afterReturn = next == '\r';
            return new Line(null);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (next >= 0 && next != '\n' && next != '\r') {
            count();
            bytes.write(next);
            next = in.read();
        }
        if (next >= 0) {
            count();
            afterReturn = next == '\r';
        }
        return new Line(bytes.toString(StandardCharsets.UTF_8));
    }

    private void count() throws TooLargeException {
        requireWithin(++size);
    }

    private void requireWithin(long bytes) throws TooLargeException {
        if (bytes > maxBytes) {
            throw new TooLargeException(maxBytes);
        }
    }
}
