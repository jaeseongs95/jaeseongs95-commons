// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** A proxy on the loopback address that takes one connection, keeps the first line of what it is asked for and refuses it with 502. */
public final class RefusingProxy implements AutoCloseable {
    private final ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    private final CompletableFuture<String> asked = new CompletableFuture<>();

    /**
     * Starts the proxy.
     *
     * @throws IOException if no port can be bound
     */
    public RefusingProxy() throws IOException {
        Thread.ofVirtual().start(this::refuse);
    }

    private void refuse() {
        try (Socket client = socket.accept();
                BufferedReader request = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))) {
            String first = request.readLine();
            if (first == null) {
                asked.completeExceptionally(new IOException("the connection ended before a request line"));
                return;
            }
            asked.complete(first);
            client.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        } catch (IOException ended) {
            asked.completeExceptionally(ended);
        }
    }

    /**
     * Returns the port the proxy listens on.
     *
     * @return the bound loopback port
     */
    public int port() {
        return socket.getLocalPort();
    }

    /**
     * The first line of the request.
     *
     * @param limit how long to wait for it
     * @return the request line
     * @throws InterruptedException if interrupted while waiting
     * @throws AssertionError if no request came within the limit or the connection failed
     */
    public String asked(Duration limit) throws InterruptedException {
        try {
            return asked.get(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException none) {
            throw new AssertionError("no request reached the proxy within " + limit, none);
        } catch (ExecutionException failed) {
            throw new AssertionError("the proxy read no request: " + failed.getCause(), failed.getCause());
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
