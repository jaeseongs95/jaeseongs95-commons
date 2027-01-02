// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerKind;

/** The plain HTTP stand-in and the test client that talks to it: what was sent is recorded, what cannot be answered fails the test. */
@Timeout(120)
@VeridgerKind("UNIT")
class TransferTestServerTest {
    private static final Duration LONG = Duration.ofSeconds(30);

    // TODO-CASE A request is recorded with its headers and multipart fields, and the reply reaches the client.
    @Test
    void aRequestIsRecordedAndAnswered() throws Exception {
        try (TransferTestServer server = TransferTestServer.start(_ -> TransferTestServer.Reply.json(201, "{}"));
                TestHttp http = new TestHttp(LONG)) {
            String body = "--b\r\nContent-Disposition: form-data; name=\"n\"\r\n\r\n1\r\n--b\r\nContent-Disposition: form-data; name=\"file\"\r\n\r\nbytes\r\n--b--\r\n";

            TestHttp.Reply reply = http.send(TestHttp.Request.of("POST", URI.create(server.url() + "/up?x=1")).header("X-Token", "t").chunkedBody(body));

            assertEquals(201, reply.status());
            assertEquals("{}", reply.text());
            assertEquals("application/json", reply.headers().firstValue("content-type").orElseThrow());
            TransferTestServer.Request request = server.requests().getFirst();
            assertEquals("POST", request.method());
            assertEquals("/up", request.path());
            assertEquals("x=1", request.query());
            assertEquals("t", request.headers().get("x-token"));
            assertEquals("1", request.requiredField("n"));
            assertArrayEquals("bytes".getBytes(StandardCharsets.UTF_8), request.file());
        }
    }

    // TODO-CASE A handler that fails answers a server error and fails the test when the server closes.
    @Test
    void aFailingHandlerFailsTheTestOnClose() throws Exception {
        TransferTestServer server = TransferTestServer.start(_ -> {
            throw new IllegalStateException("unexpected");
        });
        try (TestHttp http = new TestHttp(LONG)) {
            assertEquals(500, http.send(TestHttp.Request.of("GET", URI.create(server.url()))).status());
        } finally {
            assertThrows(AssertionError.class, server::close);
        }
    }

    // TODO-CASE A truncated answer fails the exchange and a stalled one ends when the server closes.
    @Test
    void aShortAnswerFailsAndAStalledOneEndsWithTheServer() throws Exception {
        byte[] sent = "abc".getBytes(StandardCharsets.UTF_8);
        try (TransferTestServer server = TransferTestServer.start(_ -> TransferTestServer.Reply.truncated(sent));
                TestHttp http = new TestHttp(LONG)) {
            assertThrows(IOException.class, () -> http.send(TestHttp.Request.of("GET", URI.create(server.url()))));
        }
        TransferTestServer stalled = TransferTestServer.start(_ -> TransferTestServer.Reply.stalled(sent));
        try (TestHttp http = new TestHttp(LONG); TestHttp.Stream stream = http.open(TestHttp.Request.of("GET", URI.create(stalled.url())))) {
            InputStream body = stream.body();
            assertArrayEquals(sent, body.readNBytes(sent.length));
            stalled.close();
            assertThrows(IOException.class, body::readAllBytes);
        } finally {
            stalled.close();
        }
    }

    // TODO-CASE A request that is not answered within the limit of the client times out.
    @Test
    void aRequestThatIsNotAnsweredTimesOut() throws Exception {
        CountDownLatch released = new CountDownLatch(1);
        try (TransferTestServer server = TransferTestServer.start(_ -> {
            try {
                released.await();
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
            }
            return TransferTestServer.Reply.of(200, new byte[0]);
        }); TestHttp http = new TestHttp(Duration.ofSeconds(1))) {
            try {
                assertThrows(HttpTimeoutException.class, () -> http.send(TestHttp.Request.of("GET", URI.create(server.url()))));
            } finally {
                released.countDown();
            }
        }
    }
}
