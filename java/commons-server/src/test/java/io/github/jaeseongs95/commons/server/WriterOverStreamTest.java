// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class WriterOverStreamTest {
    /** A response whose own writer must not be taken: it would add a charset to the type. */
    private static final class StreamOnly extends MockHttpServletResponse {
        @Override
        public PrintWriter getWriter() {
            throw new AssertionError("the writer of the container was asked for");
        }
    }

    // TODO-CASE The writer of the wrapped response writes UTF-8 into the stream, leaves the Content-Type as set and loses nothing without a flush.
    @Test
    void theTextReachesTheStreamAsUtf8() throws Exception {
        StreamOnly response = new StreamOnly();
        WriterOverStream wrapper = new WriterOverStream(response);
        wrapper.setContentType("application/json");

        PrintWriter writer = wrapper.getWriter();
        writer.write("{\"name\":\"가");
        // the two halves of one code point, written apart
        writer.write('\uD83D');
        writer.write('\uDE00');
        writer.print("\"}");

        assertThat(response.getContentAsByteArray()).isEqualTo("{\"name\":\"가\uD83D\uDE00\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(response.getContentType()).isEqualTo("application/json");
        assertThat(response.isCommitted()).as("writing does not commit the response").isFalse();
        assertThat(wrapper.getWriter()).isSameAs(writer);
    }

    // TODO-CASE A flush of the writer commits the response and a close of it leaves the whole text in the response.
    @Test
    void aFlushAndACloseReachTheResponse() throws Exception {
        StreamOnly flushed = new StreamOnly();
        PrintWriter writer = new WriterOverStream(flushed).getWriter();
        writer.write("a");
        writer.flush();
        StreamOnly closed = new StreamOnly();
        try (PrintWriter closing = new WriterOverStream(closed).getWriter()) {
            closing.write("b");
        }

        assertThat(flushed.isCommitted()).isTrue();
        assertThat(flushed.getContentAsByteArray()).containsExactly('a');
        assertThat(closed.getContentAsByteArray()).containsExactly('b');
    }
}
