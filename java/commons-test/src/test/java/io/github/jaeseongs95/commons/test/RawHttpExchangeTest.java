// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

/** What an HTTP client will not send reaches the server as written, and the client methods for a client of the code under test. */
@Timeout(120)
@VeridgerKind("UNIT")
class RawHttpExchangeTest {
    // TODO-CASE A request is sent byte for byte and the whole answer comes back.
    @Test
    void theRequestIsSentAsWrittenAndTheWholeAnswerComesBack() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(_ -> StubHttpServer.Reply.json(200, "{\"a\":1}"))) {
            URI url = URI.create(server.url());
            byte[] request = "POST /a/%2e%2e/b HTTP/1.1\r\nHost: x\r\nConnection: close\r\nTransfer-Encoding: chunked\r\n\r\n2\r\nab\r\n1\r\nc\r\n0\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII);

            String answer = RawHttpExchange.send(new InetSocketAddress(url.getHost(), url.getPort()), request, Duration.ofSeconds(30));

            assertTrue(answer.startsWith("HTTP/1.1 200"), answer);
            assertTrue(answer.endsWith("{\"a\":1}"), answer);
            assertEquals("/a/../b", server.requests().getFirst().path());
            assertEquals("abc", new String(server.requests().getFirst().body(), StandardCharsets.US_ASCII));
        }
    }

    // TODO-CASE A server that does not answer ends the exchange at the limit, and one that is not there fails it.
    @Test
    void anExchangeEndsAtItsLimit() throws IOException {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        try (ServerSocket silent = new ServerSocket(0, 1, loopback)) {
            InetSocketAddress address = new InetSocketAddress(loopback, silent.getLocalPort());
            assertThrows(SocketTimeoutException.class,
                    () -> RawHttpExchange.send(address, "GET / HTTP/1.1\r\n\r\n".getBytes(StandardCharsets.US_ASCII), Duration.ofMillis(200)));
        }
        InetSocketAddress closed = new InetSocketAddress(loopback, LoopbackPorts.next());
        assertThrows(IOException.class, () -> RawHttpExchange.send(closed, new byte[0], Duration.ofSeconds(30)));
    }

    // TODO-CASE A header is added to the request another client builds, and whether such a client has ended is told.
    @Test
    void aHeaderIsAddedAndTheEndOfAClientIsTold() throws InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:1/"));

        TestHttp.addHeader(request, "X-Test", "value");

        assertEquals("value", TestHttp.headerOf(request, "x-test").orElseThrow());
        HttpClient client = HttpClient.newHttpClient();
        try {
            assertFalse(TestHttp.ended(client, Duration.ofMillis(10)), "a client that was not shut down has not ended");
        } finally {
            client.close();
        }
        assertTrue(TestHttp.ended(client, Duration.ofSeconds(30)));
    }
}
