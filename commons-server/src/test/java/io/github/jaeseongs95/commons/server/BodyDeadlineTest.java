// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/** The two times of an outside answer: the headers within theirs, the body within the reader's. */
class BodyDeadlineTest {
    /** The headers that come too late end the request, although the client has no time limit over the whole exchange. */
    @Test
    @Timeout(60)
    void headersThatDoNotArriveInTimeEndTheRequest() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", _ -> {
            // never answered, until the server is stopped
        });
        server.start();
        try {
            String address = UriComponentsBuilder.newInstance().scheme("http").host(server.getAddress().getAddress().getHostAddress()).port(server.getAddress().getPort()).toUriString();
            RestClient client = HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofSeconds(5), Duration.ofMillis(200));

            assertThrows(ResourceAccessException.class, () -> client.get().uri(address).retrieve().toBodilessEntity());
        } finally {
            server.stop(0);
        }
    }

    /**
     * A body that stops arriving is given up at the reader's time. The body is a socket's, as an answer's is: closing a socket ends a read that waits on it, which closing a
     * {@link PipedInputStream} does not (its read waits while the writing thread lives).
     */
    @Test
    @Timeout(60)
    void aBodyThatStopsArrivingIsClosedAtItsTime() throws IOException {
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
                Socket client = new Socket(listener.getInetAddress(), listener.getLocalPort());
                Socket sender = listener.accept();
                InputStream body = client.getInputStream();
                BodyDeadline deadline = new BodyDeadline(body, Duration.ofMillis(200))) {
            sender.getOutputStream().write('[');
            sender.getOutputStream().flush();

            assertThrows(IOException.class, body::readAllBytes);
            assertTrue(deadline.passed());
        }
    }

    @Test
    void aBodyReadInTimeIsKept() throws IOException {
        PipedInputStream body = new PipedInputStream();
        try (body; BodyDeadline deadline = new BodyDeadline(body, Duration.ofMinutes(1))) {
            // the whole body arrives and the sender is done with it before it is read
            try (PipedOutputStream sender = new PipedOutputStream(body)) {
                sender.write('[');
            }

            assertEquals(1, body.readAllBytes().length);
            assertFalse(deadline.passed());
        }
    }
}
