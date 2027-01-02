// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

/**
 * A plain HTTP server on a free loopback port, in this process, for a test of a client that sends and receives bytes: a handler turns each request into a {@link Reply}, and every
 * request is recorded for the test to read back (the headers that were sent, the body). A reply can declare more bytes than it sends, and then stay silent or close.
 *
 * <p>A handler that fails is answered with status 500 and fails the test when the server is closed.
 */
public final class TransferTestServer implements AutoCloseable {

    /**
     * One recorded request.
     *
     * @param method request method
     * @param path request URI path
     * @param query query string, or {@code null}
     * @param headers first value of each header, keyed by the lower-case name
     * @param body the bytes of the body
     */
    public record Request(String method, String path, @Nullable String query, Map<String, String> headers, byte[] body) {

        /**
         * The text value of a field of a multipart body (the form fields of an upload), or {@code null} if it has none.
         *
         * @param name field name
         * @return the value
         */
        public @Nullable String field(String name) {
            Matcher matcher = Pattern.compile("name=\"" + Pattern.quote(name) + "\"\r\n\r\n(.*?)\r\n--", Pattern.DOTALL).matcher(latin1(body));
            return matcher.find() ? matcher.group(1) : null;
        }

        /**
         * The text value of a field that the multipart body must have.
         *
         * @param name field name
         * @return the value
         * @throws NullPointerException if the body has no such field
         */
        public String requiredField(String name) {
            return Objects.requireNonNull(field(name), () -> "the multipart body has no field " + name);
        }

        /**
         * The bytes of the part named {@code file} of a multipart body.
         *
         * @return the file bytes
         * @throws IllegalStateException if the body has no such part
         */
        public byte[] file() {
            String text = latin1(body);
            String marker = "\r\n\r\n";
            int header = text.indexOf("name=\"file\"");
            int start = header < 0 ? -1 : text.indexOf(marker, header);
            int end = start < 0 ? -1 : text.indexOf("\r\n--", start + marker.length());
            if (end < 0) {
                throw new IllegalStateException("the multipart body has no file part");
            }
            return Arrays.copyOfRange(body, start + marker.length(), end);
        }

        private static String latin1(byte[] bytes) {
            return StandardCharsets.ISO_8859_1.decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    /**
     * What the handler answers.
     *
     * @param status HTTP status
     * @param body bytes of the answer
     * @param headers response headers
     */
    public record Reply(int status, byte[] body, Map<String, String> headers) {

        /**
         * A reply without headers.
         *
         * @param status HTTP status
         * @param body bytes of the answer
         * @return the reply
         */
        public static Reply of(int status, byte[] body) {
            return new Reply(status, body, Map.of());
        }

        /**
         * A JSON reply.
         *
         * @param status HTTP status
         * @param json text of the answer
         * @return the reply
         */
        public static Reply json(int status, String json) {
            return new Reply(status, json.getBytes(StandardCharsets.UTF_8), Map.of("Content-Type", "application/json"));
        }

        /**
         * A 302 redirect.
         *
         * @param location where to
         * @return the reply
         */
        public static Reply redirect(String location) {
            return new Reply(302, new byte[0], Map.of("Location", location));
        }

        /**
         * A 200 answer that declares more bytes than it sends, then goes silent until the server is closed: a client that does not give up by itself waits for it until the test ends.
         *
         * @param body the bytes that are sent
         * @return the reply
         */
        public static Reply stalled(byte[] body) {
            return stalled(200, body);
        }

        /**
         * As {@link #stalled(byte[])}, with another status.
         *
         * @param status HTTP status
         * @param body the bytes that are sent
         * @return the reply
         */
        public static Reply stalled(int status, byte[] body) {
            return new Reply(status, body, Map.of(DECLARED_LENGTH, Integer.toString(body.length + 10), STALL, ""));
        }

        /**
         * A 200 answer that declares more bytes than it sends and then closes the connection.
         *
         * @param body the bytes that are sent
         * @return the reply
         */
        public static Reply truncated(byte[] body) {
            return new Reply(200, body, Map.of(DECLARED_LENGTH, Integer.toString(body.length + 10)));
        }
    }

    private static final String DECLARED_LENGTH = "X-Test-Declared-Length";
    private static final String STALL = "X-Test-Stall";

    private final HttpServer server;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    /** Counted down when the server is closed: it ends the silence of a stalled answer. */
    private final CountDownLatch closing = new CountDownLatch(1);
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<Throwable> failures = new CopyOnWriteArrayList<>();

    private TransferTestServer(HttpServer server) {
        this.server = server;
    }

    /**
     * Starts the server; the handler may be called from several threads at once.
     *
     * @param handler turns a request into a reply
     * @return the started server
     * @throws IOException if no port can be bound
     */
    public static TransferTestServer start(Function<Request, Reply> handler) throws IOException {
        Objects.requireNonNull(handler, "handler");
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        TransferTestServer self = new TransferTestServer(server);
        server.setExecutor(self.workers);
        server.createContext("/", exchange -> self.handle(exchange, handler));
        server.start();
        return self;
    }

    private void handle(HttpExchange exchange, Function<Request, Reply> handler) throws IOException {
        Map<String, String> headers = new HashMap<>();
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT), values.getFirst()));
        Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), exchange.getRequestURI().getQuery(), Map.copyOf(headers),
                exchange.getRequestBody().readAllBytes());
        requests.add(request);
        Reply reply = answer(handler, request);
        String declared = reply.headers().get(DECLARED_LENGTH);
        reply.headers().forEach((name, value) -> {
            if (!DECLARED_LENGTH.equals(name) && !STALL.equals(name)) {
                exchange.getResponseHeaders().add(name, value);
            }
        });
        exchange.sendResponseHeaders(reply.status(), declared != null ? Long.parseLong(declared) : reply.body().length == 0 ? -1 : reply.body().length);
        try {
            if (reply.body().length > 0) {
                exchange.getResponseBody().write(reply.body());
                exchange.getResponseBody().flush();
            }
            if (reply.headers().containsKey(STALL)) {
                untilClosed();
            }
            exchange.close();
        } catch (IOException shortBody) {
            // The server cannot finish a body shorter than the length it declared: the client sees the connection end.
            exchange.getResponseBody().close();
        }
    }

    private Reply answer(Function<Request, Reply> handler, Request request) {
        try {
            return Objects.requireNonNull(handler.apply(request), "the reply");
        } catch (Throwable failure) {
            failures.add(failure);
            return Reply.of(500, new byte[0]);
        }
    }

    private void untilClosed() {
        try {
            closing.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * The address of the server, {@code http://127.0.0.1:<port>}.
     *
     * @return the base URL
     */
    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * The requests that arrived so far, in order.
     *
     * @return immutable copy
     */
    public List<Request> requests() {
        synchronized (requests) {
            return List.copyOf(requests);
        }
    }

    /**
     * Stops the server.
     *
     * @throws AssertionError if a handler failed
     */
    @Override
    public void close() {
        closing.countDown();
        server.stop(0);
        workers.shutdownNow();
        Failures.report("the handler of the test server", failures);
    }
}
