// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

/**
 * A response whose writer writes UTF-8 into the output stream of the response. A container labels what is written through its own writer with a {@code charset} in the {@code Content-Type},
 * also for a type such as JSON that takes none (RFC 8259, section 11); through this writer the {@code Content-Type} stays as it was set, for code that asks for a writer and cannot be changed.
 *
 * <p>Text is handed to the stream of the response with every write, so none is lost when the writer is neither flushed nor closed; only {@code flush} and {@code close} flush the response.
 * The writer is the only way to the body of this response, as the Servlet API asks.
 */
public final class WriterOverStream extends HttpServletResponseWrapper {
    private @Nullable PrintWriter writer;

    /**
     * Wraps a response.
     *
     * @param response the response to write to
     * @throws IllegalArgumentException when {@code response} is null
     */
    public WriterOverStream(HttpServletResponse response) {
        super(response);
    }

    @Override
    public PrintWriter getWriter() throws IOException {
        // A response has one writer, and what one writer holds back is not lost to a second.
        if (writer == null) {
            writer = new PrintWriter(new Handing(getOutputStream()));
        }
        return writer;
    }

    /** Encodes into the stream at once, without flushing the stream, which would commit the response. */
    private static final class Handing extends Writer {
        private final ServletOutputStream stream;
        private final OutputStreamWriter encoder;

        private Handing(ServletOutputStream stream) {
            this.stream = stream;
            this.encoder = new OutputStreamWriter(new FilterOutputStream(stream) {
                @Override
                public void write(byte[] bytes, int offset, int length) throws IOException {
                    out.write(bytes, offset, length);
                }

                @Override
                public void flush() {
                    // The encoder is emptied after every write; the response is flushed by Handing.flush only.
                }
            }, StandardCharsets.UTF_8);
        }

        @Override
        public void write(char[] text, int offset, int length) throws IOException {
            encoder.write(text, offset, length);
            encoder.flush();
        }

        @Override
        public void flush() throws IOException {
            encoder.flush();
            stream.flush();
        }

        @Override
        public void close() throws IOException {
            encoder.close();
        }
    }
}
