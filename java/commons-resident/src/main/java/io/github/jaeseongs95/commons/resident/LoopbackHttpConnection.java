// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * One connection over the loopback, for one HTTP request to a resident program and its answer. It is made before anything is sent, and what is sent goes over this connection and
 * no other one, so a client can look in between who has taken it.
 *
 * <p>The clients of the JDK do not allow that: {@code HttpURLConnection} makes another connection by itself and sends the headers once more when the first one fails, and
 * {@code java.net.http.HttpClient} does not tell when it has made one. What the program answers with is little of HTTP: a status, a few headers, and a body that has a length,
 * comes in chunks or lasts until the end.
 */
public final class LoopbackHttpConnection implements Closeable {

    /** The header of a request whose body waits for the program to take it. */
    public static final String EXPECT = "Expect";
    /** The value of {@link #EXPECT}. */
    public static final String CONTINUE_FIRST = "100-continue";

    private static final byte[] LOOPBACK = {127, 0, 0, 1};
    private static final String POST = "POST";
    private static final String LINE_END = "\r\n";
    private static final int CONTINUE = 100;
    private static final int STATUS_BEGIN = "HTTP/1.1 ".length();
    private static final int STATUS_END = STATUS_BEGIN + 3;
    private static final int NO_CONTENT = 204;
    /** The length of a body whose sender declared none. */
    private static final long UNDECLARED = -1;

    private final Socket socket;
    private final InputStream in;
    private final int maxHeadBytes;
    private final Map<String, String> headers = new LinkedHashMap<>();
    private int status;
    /** What the head that is being read, or what stands between two chunks, may still take. */
    private int headBytesLeft;

    private LoopbackHttpConnection(Socket socket, int maxHeadBytes) throws IOException {
        this.socket = socket;
        this.in = new BufferedInputStream(socket.getInputStream());
        this.maxHeadBytes = maxHeadBytes;
        this.headBytesLeft = maxHeadBytes;
    }

    /**
     * A connection to the program that listens at this port of 127.0.0.1. No proxy is used.
     *
     * @param port the port
     * @param connectTimeoutMillis how long the connection may take
     * @param readTimeoutMillis how long each wait for the answer lasts, or 0 for one that takes the time that it takes
     * @param maxHeadBytes the most that the head of an answer, and what stands between two chunks, may take
     * @return the connection
     * @throws java.net.ConnectException when nothing listens there
     * @throws IOException when the connection cannot be made
     */
    public static LoopbackHttpConnection to(int port, int connectTimeoutMillis, int readTimeoutMillis, int maxHeadBytes) throws IOException {
        Socket socket = new Socket(Proxy.NO_PROXY);
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(readTimeoutMillis);
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(LOOPBACK), port), connectTimeoutMillis);
            return new LoopbackHttpConnection(socket, maxHeadBytes);
        } catch (IOException | RuntimeException failure) {
            try {
                socket.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * Sends the request and waits for the head of its answer. With the header {@link #EXPECT} the body is sent only after the program answered that it goes on; when it answers
     * with anything else, that is the answer and the body is never sent.
     *
     * @param method the method of HTTP
     * @param path the path
     * @param requestHeaders the headers, besides {@code Host}, {@code Connection} and {@code Content-Length}
     * @param body the body, empty for a request without one
     * @throws IOException when a header value has more than one line, the request cannot be sent or the answer is not understood
     */
    public void send(String method, String path, Map<String, String> requestHeaders, byte[] body) throws IOException {
        StringBuilder head = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1").append(LINE_END);
        head.append("Host: 127.0.0.1:").append(socket.getPort()).append(LINE_END);
        head.append("Connection: close").append(LINE_END);
        for (Map.Entry<String, String> header : requestHeaders.entrySet()) {
            String value = header.getValue();
            if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IOException("the value of the header " + header.getKey() + " has more than one line");
            }
            head.append(header.getKey()).append(": ").append(value).append(LINE_END);
        }
        if (body.length > 0 || POST.equals(method)) {
            head.append("Content-Length: ").append(body.length).append(LINE_END);
        }
        head.append(LINE_END);
        OutputStream out = socket.getOutputStream();
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (!CONTINUE_FIRST.equals(requestHeaders.get(EXPECT))) {
            out.write(body);
            readHead();
            return;
        }
        readHead();
        if (status == CONTINUE) {
            headers.clear();
            headBytesLeft = maxHeadBytes;
            out.write(body);
            readHead();
        }
    }

    private void readHead() throws IOException {
        String first = line();
        if (!first.startsWith("HTTP/1.") || first.length() < STATUS_END) {
            throw new IOException("the answer is not one of HTTP");
        }
        try {
            status = Integer.parseInt(first.substring(STATUS_BEGIN, STATUS_END));
        } catch (NumberFormatException noStatus) {
            throw new IOException("the answer has no status", noStatus);
        }
        for (String line = line(); !line.isEmpty(); line = line()) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new IOException("the answer has a header without a name");
            }
            headers.putIfAbsent(line.substring(0, colon).toLowerCase(Locale.ROOT), line.substring(colon + 1).strip());
        }
    }

    /** A line of the head, or of what stands between two chunks, without its end. */
    private String line() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int next = in.read(); next != '\n'; next = in.read()) {
            if (next < 0) {
                throw new EOFException("the connection ended before the answer did");
            }
            headBytesLeft--;
            if (headBytesLeft < 0) {
                throw new IOException("the head of the answer is larger than " + maxHeadBytes + " bytes");
            }
            if (next != '\r') {
                line.write(next);
            }
        }
        return line.toString(StandardCharsets.ISO_8859_1);
    }

    /**
     * The status of the answer.
     *
     * @return the status
     */
    public int status() {
        return status;
    }

    /**
     * The value of a header of the answer.
     *
     * @param name the name, in any case
     * @return the first value, or {@code null} when the answer has none
     */
    public @Nullable String header(String name) {
        return headers.get(name.toLowerCase(Locale.ROOT));
    }

    /**
     * The length of the body as the program declared it.
     *
     * @return the length, or -1 when it declared none
     * @throws IOException when what it declared is no length
     */
    public long declaredLength() throws IOException {
        String declared = header("Content-Length");
        if (declared == null) {
            return UNDECLARED;
        }
        try {
            long length = Long.parseLong(declared);
            if (length >= 0) {
                return length;
            }
        } catch (NumberFormatException noNumber) {
            throw new IOException("the answer has an unusable length", noNumber);
        }
        throw new IOException("the answer has an unusable length");
    }

    /**
     * The body of the answer, to be asked for once: it is read from the connection and ends with it. One that breaks off before its declared end is an {@link IOException} and
     * never an end of the body.
     *
     * @return the body
     * @throws IOException when the declared length is no length
     */
    public InputStream body() throws IOException {
        boolean chunked = "chunked".equalsIgnoreCase(header("Transfer-Encoding"));
        return new Body(chunked, chunked || status == NO_CONTENT ? 0 : declaredLength());
    }

    /** Ends the connection; a read that waits in another thread ends with it. */
    @Override
    public void close() throws IOException {
        socket.close();
    }

    /** The bytes of the body, without the signs that stand between its chunks. */
    private final class Body extends InputStream {

        private final boolean chunked;
        /** What is left of the body, or of the chunk that is being read; {@link #UNDECLARED}: all that comes. */
        private long left;
        private boolean first = true;
        private boolean ended;

        Body(boolean chunked, long left) {
            this.chunked = chunked;
            this.left = left;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] bytes, int from, int length) throws IOException {
            Objects.checkFromIndexSize(from, length, bytes.length);
            if (length == 0) {
                return 0;
            }
            if (left == 0 && chunked && !ended) {
                nextChunk();
            }
            if (left == 0) {
                return -1;
            }
            int count = in.read(bytes, from, left < 0 ? length : (int) Math.min(length, left));
            if (count < 0 && left > 0) {
                throw new EOFException("the connection ended before the answer did");
            }
            if (left > 0) {
                left -= count;
            }
            return count;
        }

        private void nextChunk() throws IOException {
            headBytesLeft = maxHeadBytes;
            if (!first && !line().isEmpty()) {
                throw new IOException("the answer has a chunk that is longer than its length");
            }
            first = false;
            String size = line();
            int extension = size.indexOf(';');
            try {
                left = Long.parseLong((extension < 0 ? size : size.substring(0, extension)).strip(), 16);
            } catch (NumberFormatException noNumber) {
                throw new IOException("the answer has a chunk of an unusable length", noNumber);
            }
            if (left < 0) {
                throw new IOException("the answer has a chunk of an unusable length");
            }
            if (left == 0) {
                ended = true;
                // the headers after the last chunk say nothing that a client of the program asks for
                String trailer = line();
                while (!trailer.isEmpty()) {
                    trailer = line();
                }
            }
        }
    }
}
