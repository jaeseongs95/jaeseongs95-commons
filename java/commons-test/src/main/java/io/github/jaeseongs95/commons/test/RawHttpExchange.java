// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A request exactly as the test wrote it, over one connection: for what an HTTP client does not send, because it puts a request into a normal form (an empty {@code Host} header, a
 * path with dot segments, a body in chunks of the test's choosing, a length that is not true).
 */
public final class RawHttpExchange {
    private RawHttpExchange() {
    }

    /**
     * Sends the bytes and reads until the server closes the connection, so the request asks for that ({@code Connection: close}).
     *
     * @param server where to connect
     * @param request the bytes to send, the whole request
     * @param limit how long the exchange may take, from connecting to the last byte
     * @return everything the server sent, as UTF-8 text: status line, headers and body
     * @throws SocketTimeoutException if the exchange did not end within the limit
     * @throws IOException if the connection fails
     * @throws InterruptedException if interrupted
     */
    public static String send(InetSocketAddress server, byte[] request, Duration limit) throws IOException, InterruptedException {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(request, "request");
        // The socket is the resource that is closed first: closing it is what ends a task that still waits for the server.
        try (ExecutorService worker = Executors.newVirtualThreadPerTaskExecutor(); Socket socket = new Socket()) {
            Future<byte[]> answer = worker.submit(() -> {
                socket.connect(server);
                OutputStream out = socket.getOutputStream();
                out.write(request);
                out.flush();
                return socket.getInputStream().readAllBytes();
            });
            try {
                return new String(answer.get(limit.toNanos(), TimeUnit.NANOSECONDS), StandardCharsets.UTF_8);
            } catch (TimeoutException late) {
                SocketTimeoutException timeout = new SocketTimeoutException("the exchange with " + server + " did not end within " + limit);
                timeout.initCause(late);
                throw timeout;
            } catch (ExecutionException failed) {
                throw new IOException("the exchange with " + server + " failed: " + failed.getCause(), failed.getCause());
            }
        }
    }
}
