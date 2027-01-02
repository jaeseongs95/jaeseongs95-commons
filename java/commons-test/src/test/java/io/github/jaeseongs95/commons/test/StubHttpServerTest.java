// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The plain HTTP stand-in and the test client that talks to it: what was sent is recorded, what cannot be answered fails the test. */
@Timeout(120)
@VeridgerKind("UNIT")
class StubHttpServerTest {
    private static final Duration LONG = Duration.ofSeconds(30);

    @Test
    @VeridgerCase("CF-TC-UNIT-0260")
    void aRequestIsRecordedAndAnswered() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(_ -> StubHttpServer.Reply.json(201, "{}"));
                TestHttp http = new TestHttp(LONG)) {
            String body = "--b\r\nContent-Disposition: form-data; name=\"n\"\r\n\r\n1\r\n--b\r\nContent-Disposition: form-data; name=\"file\"\r\n\r\nbytes\r\n--b--\r\n";

            TestHttp.Reply reply = http.send(TestHttp.Request.of("POST", URI.create(server.url() + "/up?x=1")).header("X-Token", "t").chunkedBody(body));

            assertEquals(201, reply.status());
            assertEquals("{}", reply.text());
            assertEquals("application/json", reply.headers().firstValue("content-type").orElseThrow());
            StubHttpServer.Request request = server.requests().getFirst();
            assertEquals("POST", request.method());
            assertEquals("/up", request.path());
            assertEquals("x=1", request.query());
            assertEquals("t", request.headers().get("x-token"));
            assertEquals("1", request.requiredField("n"));
            assertArrayEquals("bytes".getBytes(StandardCharsets.UTF_8), request.file());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0261")
    void aFailingHandlerFailsTheTestOnClose() {
        AtomicInteger status = new AtomicInteger();

        assertThrows(AssertionError.class, () -> {
            try (StubHttpServer server = StubHttpServer.start(_ -> {
                throw new IllegalStateException("unexpected");
            }); TestHttp http = new TestHttp(LONG)) {
                status.set(http.send(TestHttp.Request.of("GET", URI.create(server.url()))).status());
            }
        });

        assertEquals(500, status.get());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0262")
    void aShortAnswerFailsAndAStalledOneEndsWithTheServer() throws Exception {
        byte[] sent = "abc".getBytes(StandardCharsets.UTF_8);
        try (StubHttpServer server = StubHttpServer.start(_ -> StubHttpServer.Reply.truncated(sent));
                TestHttp http = new TestHttp(LONG)) {
            assertThrows(IOException.class, () -> http.send(TestHttp.Request.of("GET", URI.create(server.url()))));
        }
        try (TestHttp http = new TestHttp(LONG)) {
            TestHttp.Stream stream;
            try (StubHttpServer stalled = StubHttpServer.start(_ -> StubHttpServer.Reply.stalled(sent))) {
                stream = http.open(TestHttp.Request.of("GET", URI.create(stalled.url())));
                assertArrayEquals(sent, stream.body().readNBytes(sent.length));
            }
            // the server is gone, and the answer with it
            try (stream) {
                assertThrows(IOException.class, () -> stream.body().readAllBytes());
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0263")
    void aRequestThatIsNotAnsweredTimesOut() throws Exception {
        CountDownLatch released = new CountDownLatch(1);
        try (StubHttpServer server = StubHttpServer.start(_ -> {
            try {
                released.await();
            } catch (InterruptedException stop) {
                Thread.currentThread().interrupt();
            }
            return StubHttpServer.Reply.of(200, new byte[0]);
        }); TestHttp http = new TestHttp(Duration.ofSeconds(1))) {
            try {
                assertThrows(HttpTimeoutException.class, () -> http.send(TestHttp.Request.of("GET", URI.create(server.url()))));
            } finally {
                released.countDown();
            }
        }
    }

    // TODO-CASE A multipart body with no file part is refused when the file is asked for.
    @Test
    void aBodyWithNoFilePartHasNoFile() throws Exception {
        try (StubHttpServer server = StubHttpServer.start(_ -> StubHttpServer.Reply.of(204, new byte[0]));
                TestHttp http = new TestHttp(LONG)) {
            String body = "--b\r\nContent-Disposition: form-data; name=\"n\"\r\n\r\n1\r\n--b--\r\n";

            http.send(TestHttp.Request.of("POST", URI.create(server.url())).body(body));

            StubHttpServer.Request request = server.requests().getFirst();
            assertThrows(IllegalStateException.class, request::file);
        }
    }

    // TODO-CASE Two requests are handled at the same time.
    @Test
    void requestsAreHandledAtTheSameTime() throws Exception {
        CyclicBarrier both = new CyclicBarrier(2);
        try (StubHttpServer server = StubHttpServer.start(_ -> {
            try {
                both.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException | BrokenBarrierException | TimeoutException alone) {
                throw new AssertionError("the other request was not handled meanwhile", alone);
            }
            return StubHttpServer.Reply.of(200, new byte[0]);
        }); TestHttp http = new TestHttp(Duration.ofSeconds(60))) {
            TestHttp.Request get = TestHttp.Request.of("GET", URI.create(server.url()));

            CompletableFuture<TestHttp.Reply> first = http.sendAsync(get);
            CompletableFuture<TestHttp.Reply> second = http.sendAsync(get);

            assertEquals(200, first.get(60, TimeUnit.SECONDS).status());
            assertEquals(200, second.get(60, TimeUnit.SECONDS).status());
        }
    }
}
