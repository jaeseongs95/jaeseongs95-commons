// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The events of an answer, and the most that one of them may hold. */
@VeridgerKind("UNIT")
class ServerSentEventsTest {

    private static final int MAX = 64 * 1024;

    private static List<ServerSentEvents.Event> all(boolean events, InputStream body) throws IOException {
        ServerSentEvents stream = new ServerSentEvents(body, events, MAX);
        List<ServerSentEvents.Event> out = new ArrayList<>();
        for (ServerSentEvents.Event event = stream.next(); event != null; event = stream.next()) {
            out.add(event);
        }
        return out;
    }

    private static InputStream text(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    /** A body of {@code size} bytes of one letter, made as it is read. */
    private static InputStream letters(long size) {
        return new InputStream() {
            private long left = size;

            @Override
            public int read() {
                return left-- > 0 ? 'a' : -1;
            }
        };
    }

    // TODO-CASE Events end at a blank line after any line end, their data lines are joined, what follows the last blank line is no event, and a body that is no stream is one event.
    @Test
    void eventsAreReadLineByLine() throws IOException {
        assertThat(all(true, text("id: 1\r\ndata: {\"a\":\r\ndata: 1}\r\n\r\n: alive\r\rdata: tail")))
                .extracting(ServerSentEvents.Event::fields, ServerSentEvents.Event::data)
                .containsExactly(tuple(List.of("id: 1"), "{\"a\":\n1}"), tuple(List.of(), ""));
        assertThat(all(false, text("{\"id\":3}"))).singleElement().satisfies(event -> assertThat(event.data()).isEqualTo("{\"id\":3}"));
        assertThat(all(false, text(""))).isEmpty();
    }

    // TODO-CASE Only one space after the colon of a data line is taken off; every further blank belongs to the data, and the event is sent again as it came.
    @Test
    void onlyOneSpaceAfterTheColonIsTakenOff() throws IOException {
        List<ServerSentEvents.Event> read = all(true, text("data:   three\ndata:\ttab\ndata:none\ndata:\n\n"));

        assertThat(read).singleElement().satisfies(event -> {
            assertThat(event.data()).isEqualTo("  three\n\ttab\nnone\n");
            assertThat(new String(event.bytes(), StandardCharsets.UTF_8)).isEqualTo("data:   three\ndata: \ttab\ndata: none\ndata: \n\n");
        });
    }

    // TODO-CASE An event, one line of it or a body that is no stream larger than the limit is refused with the limit, and one of the limit is read whole.
    @Test
    void anEventLargerThanTheLimitIsRefused() throws IOException {
        long over = MAX + 1L;
        assertThatThrownBy(() -> all(false, letters(over))).isInstanceOf(ServerSentEvents.TooLargeException.class).hasMessageContaining(String.valueOf(MAX));
        assertThatThrownBy(() -> all(true, new SequenceInputStream(text("data: "), letters(over)))).isInstanceOf(ServerSentEvents.TooLargeException.class);
        // many lines that are each small but together too large
        try (InputStream lines = new InputStream() {
            private long left = over + 4096;
            private int column;

            @Override
            public int read() {
                if (left-- <= 0) {
                    return -1;
                }
                return ++column % 1024 == 0 ? '\n' : 'b';
            }
        }) {
            assertThatThrownBy(() -> all(true, lines)).isInstanceOf(ServerSentEvents.TooLargeException.class);
        }

        assertThat(all(false, letters(MAX))).singleElement().satisfies(event -> assertThat(event.data()).hasSize(MAX));
    }

    // TODO-CASE Comment lines of an event are counted and only the last is kept.
    @Test
    void commentLinesAreCountedAndNotKept() throws IOException {
        String comments = ":\n".repeat(MAX / 2);

        assertThat(all(true, text(comments + "\ndata: 1\n\n"))).extracting(ServerSentEvents.Event::fields, ServerSentEvents.Event::data)
                .containsExactly(tuple(List.of(), ""), tuple(List.of(), "1"));
        assertThatThrownBy(() -> all(true, text(comments + ":\n\n"))).isInstanceOf(IOException.class).hasMessageContaining(String.valueOf(MAX));
    }

    // TODO-CASE The limit counts the bytes that are read, not the characters, in a stream and in a body that is no stream.
    @Test
    void theLimitCountsBytes() throws IOException {
        // "data:" and the line feed take 6 bytes of the event
        int room = MAX - 6;
        String fits = "한".repeat(room / 3) + "a".repeat(room % 3);

        assertThat(all(true, text("data:" + fits + "\n\n"))).singleElement().satisfies(event -> assertThat(event.data()).isEqualTo(fits));
        assertThatThrownBy(() -> all(true, text("data:" + fits + "a\n\n"))).isInstanceOf(IOException.class);
        String body = "한".repeat(MAX / 3) + "a".repeat(MAX % 3);
        assertThat(all(false, text(body))).singleElement().satisfies(event -> assertThat(event.data()).isEqualTo(body));
        assertThatThrownBy(() -> all(false, text(body + "a"))).isInstanceOf(IOException.class);
    }

    // TODO-CASE The limit is of one event and not of the stream, and each event has its own fields and data.
    @Test
    void theLimitIsOfOneEvent() throws IOException {
        String data = "a".repeat(MAX / 4);
        StringBuilder stream = new StringBuilder();
        for (int no = 1; no <= 5; no++) {
            stream.append("event: message\r\nid: ").append(no).append("\r\ndata: ").append(data).append("\r\n\r\n");
        }

        assertThat(all(true, text(stream.toString()))).hasSize(5).last().satisfies(event -> {
            assertThat(event.fields()).containsExactly("event: message", "id: 5");
            assertThat(event.data()).isEqualTo(data);
        });
    }
}
