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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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

    /** A body that cannot be closed when its time passes is still told apart from a body read in time. */
    @Test
    @Timeout(60)
    void aBodyThatCannotBeClosedHasStillPassedItsTime() throws InterruptedException {
        CountDownLatch closing = new CountDownLatch(1);
        InputStream body = new InputStream() {
            @Override
            public int read() {
                return -1;
            }

            @Override
            public void close() throws IOException {
                closing.countDown();
                throw new IOException("cannot close");
            }
        };

        try (BodyDeadline deadline = new BodyDeadline(body, Duration.ZERO)) {
            assertTrue(closing.await(30, TimeUnit.SECONDS), "the body is closed when the time passes");
            assertTrue(deadline.passed());
        }
    }

    /** What the client sends and follows is what the size limit of a reader counts on: no compressed answer is asked for, and a redirect is the answer itself. */
    @Test
    @Timeout(60)
    void theClientAsksForNoCompressionAndFollowsNoRedirectItWasNotToldTo() throws IOException {
        List<String> asked = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                asked.add(exchange.getRequestURI().getPath() + " " + exchange.getRequestHeaders().getFirst("Accept-Encoding"));
                exchange.getResponseHeaders().set("Location", "/other");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        server.start();
        try {
            String address = UriComponentsBuilder.newInstance().scheme("http").host(server.getAddress().getAddress().getHostAddress()).port(server.getAddress().getPort()).path("/first").toUriString();
            RestClient client = HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofSeconds(30), Duration.ofSeconds(30));

            assertEquals(302, client.get().uri(address).retrieve().toBodilessEntity().getStatusCode().value());
            assertEquals(List.of("/first null"), asked);
        } finally {
            server.stop(0);
        }
    }
}
