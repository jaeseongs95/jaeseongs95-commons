// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** A server that sends a status line and then one header byte every 50 ms, so that every single read answers in time but the headers never end. */
final class TrickledHeaders implements AutoCloseable {
    private final ServerSocket listener;
    private final CountDownLatch ended = new CountDownLatch(1);
    private final Thread sender;

    TrickledHeaders() throws IOException {
        listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        sender = Thread.ofVirtual().start(this::answer);
    }

    int port() {
        return listener.getLocalPort();
    }

    private void answer() {
        try (Socket client = listener.accept()) {
            OutputStream out = client.getOutputStream();
            out.write("HTTP/1.1 200 OK\r\nX-Slow: ".getBytes(StandardCharsets.US_ASCII));
            do {
                out.write('x');
                out.flush();
            } while (!ended.await(50, TimeUnit.MILLISECONDS));
        } catch (IOException gone) {
            // the client closed the connection, or no client came before the end of the test
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() throws IOException {
        ended.countDown();
        listener.close();
        try {
            sender.join();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
