// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertificateException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.TlsStandIn;
import org.veridger.adapter.junit5.VeridgerKind;

/** A GET to checked addresses only. Names end in {@code .invalid} (RFC 2606): no resolver answers them, so only a given address can be the server reached. */
@VeridgerKind("SEC")
@Timeout(120)
class PinnedHttpGetTest {
    private static final String HOST = "server.invalid";
    private static final List<InetAddress> LOOPBACK = List.of(InetAddress.getLoopbackAddress());
    /** A limit that no test is meant to reach. */
    private static final Duration UNREACHED = Duration.ofMinutes(1);

    private final AtomicInteger redirected = new AtomicInteger();
    private final BlockingQueue<Boolean> sentAll = new LinkedBlockingQueue<>();
    private final CountDownLatch testEnded = new CountDownLatch(1);
    private HttpServer server;

    private static SSLContext jvmDefault() {
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        answer("/ok", "{\"keys\":[]}".getBytes(StandardCharsets.UTF_8));
        answer("/exact", "A".repeat(128).getBytes(StandardCharsets.UTF_8));
        answer("/huge", "B".repeat(200).getBytes(StandardCharsets.UTF_8));
        server.createContext("/host", exchange -> {
            byte[] body = (exchange.getRequestHeaders().getFirst("Host") + " " + exchange.getRequestHeaders().getFirst("Accept")).getBytes(StandardCharsets.UTF_8);
            try (exchange) {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.createContext("/redirect", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().add("Location", "/target");
                exchange.sendResponseHeaders(302, -1);
            }
        });
        server.createContext("/target", exchange -> {
            try (exchange) {
                redirected.incrementAndGet();
                exchange.sendResponseHeaders(200, -1);
            }
        });
        for (int status : new int[] {200, 500}) {
            server.createContext("/endless-" + status, exchange -> {
                boolean sent = false;
                try (OutputStream out = exchange.getResponseBody()) {
                    exchange.sendResponseHeaders(status, 0);
                    for (int mebibyte = 0; mebibyte < 64; mebibyte++) {
                        out.write(new byte[1 << 20]);
                    }
                    sent = true;
                } finally {
                    sentAll.add(sent);
                }
            });
        }
        server.createContext("/trickle", exchange -> {
            try (exchange; OutputStream out = exchange.getResponseBody()) {
                exchange.sendResponseHeaders(200, 0);
                do {
                    out.write('x');
                    out.flush();
                } while (!testEnded.await(50, TimeUnit.MILLISECONDS));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        testEnded.countDown();
        server.stop(0);
    }

    private void answer(String path, byte[] body) {
        server.createContext(path, exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().add("Cache-Control", "max-age=300");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
    }

    private URI at(String path) {
        return URI.create("http://" + HOST + ":" + server.getAddress().getPort() + path);
    }

    private static PinnedHttpGet.Response get(URI uri, int maxBytes) throws IOException {
        return new PinnedHttpGet(PinnedHttpGetTest::jvmDefault).get(uri, LOOPBACK, Map.of("Accept", "application/json"), UNREACHED, maxBytes);
    }

    // TODO-CASE The given address is reached under the name of the URI, with the request headers, and the answer is read.
    @Test
    void connectsToTheGivenAddressUnderTheNameOfTheUri() throws IOException {
        PinnedHttpGet.Response ok = get(at("/ok"), 1024);

        assertEquals(200, ok.status());
        assertArrayEquals("{\"keys\":[]}".getBytes(StandardCharsets.UTF_8), ok.body());
        assertEquals(List.of("max-age=300"), ok.headers().get("cache-control"));
        assertEquals(HOST + ":" + server.getAddress().getPort() + " application/json", new String(get(at("/host"), 1024).body(), StandardCharsets.UTF_8));
    }

    // TODO-CASE No redirect is followed and the body of another status is not read.
    @Test
    void followsNoRedirectAndReadsNoRefusal() throws Exception {
        PinnedHttpGet.Response redirect = get(at("/redirect"), 1024);

        assertEquals(302, redirect.status());
        assertEquals(0, redirect.body().length);
        assertEquals(0, redirected.get());
        assertEquals(500, get(at("/endless-500"), 128).status());
        assertFalse(sentAll.take(), "the body of a refusal is read");
    }

    // TODO-CASE A body of the limit is taken, a longer one is refused without reading the rest.
    @Test
    void holdsTheSizeLimit() throws Exception {
        assertEquals(128, get(at("/exact"), 128).body().length);
        assertTrue(assertThrows(IOException.class, () -> get(at("/huge"), 128)).getMessage().contains("exceeded 128 bytes"));
        assertTrue(assertThrows(IOException.class, () -> get(at("/endless-200"), 128)).getMessage().contains("exceeded 128 bytes"));
        assertFalse(sentAll.take(), "the rest of a body that is too large is read");
    }

    // TODO-CASE A body that keeps arriving slowly ends at the time of the exchange.
    @Test
    void aSlowBodyIsATimeout() {
        PinnedHttpGet pinned = new PinnedHttpGet(PinnedHttpGetTest::jvmDefault);

        assertThrows(HttpTimeoutException.class, () -> pinned.get(at("/trickle"), LOOPBACK, Map.of(), Duration.ofMillis(600), 1_000_000));
    }

    // TODO-CASE Headers that keep arriving a little at a time end at the time of the exchange.
    @Test
    void slowHeadersAreATimeout() throws IOException {
        PinnedHttpGet pinned = new PinnedHttpGet(PinnedHttpGetTest::jvmDefault);
        try (TrickledHeaders headers = new TrickledHeaders()) {
            URI uri = URI.create("http://" + HOST + ":" + headers.port() + "/a");

            assertThrows(HttpTimeoutException.class, () -> pinned.get(uri, LOOPBACK, Map.of(), Duration.ofMillis(600), 128));
        }
    }

    // TODO-CASE The time of the exchange starts once the client is built.
    @Test
    void theTimeStartsOnceTheClientIsBuilt() throws IOException {
        AtomicLong now = new AtomicLong();
        // Building the client takes twice the time of the exchange, as the clock of the request tells it: no time passes after it.
        PinnedHttpGet slowBuild = new PinnedHttpGet(() -> {
            now.addAndGet(UNREACHED.multipliedBy(2).toNanos());
            return jvmDefault();
        }, now::get);

        assertEquals(200, slowBuild.get(at("/ok"), LOOPBACK, Map.of(), UNREACHED, 1024).status());
    }

    // TODO-CASE A certificate of the URI's host that the context trusts is accepted; one of another host is refused before any request.
    @Test
    void theCertificateMustNameTheHost(@TempDir Path folder, @TempDir Path other) throws Exception {
        try (TlsStandIn named = new TlsStandIn(folder, List.of("dns:" + HOST), _ -> new TlsStandIn.Reply(200, "{}"));
                TlsStandIn misnamed = new TlsStandIn(other, List.of("dns:other.invalid"), _ -> new TlsStandIn.Reply(200, "{}"))) {
            SSLContext trustingNamed = named.trustingClient();
            SSLContext trustingMisnamed = misnamed.trustingClient();

            PinnedHttpGet.Response ok = new PinnedHttpGet(() -> trustingNamed)
                    .get(URI.create("https://" + HOST + ":" + named.port() + "/a"), LOOPBACK, Map.of(), UNREACHED, 1024);
            SSLHandshakeException refused = assertThrows(SSLHandshakeException.class, () -> new PinnedHttpGet(() -> trustingMisnamed)
                    .get(URI.create("https://" + HOST + ":" + misnamed.port() + "/a"), LOOPBACK, Map.of(), UNREACHED, 1024));

            assertEquals(200, ok.status());
            assertEquals("/a", named.received.getFirst().path());
            // the check of the name fails with a plain CertificateException; an untrusted certificate fails with a subclass of it
            assertEquals(CertificateException.class, rootCause(refused).getClass());
            assertTrue(misnamed.received.isEmpty());
        }
    }

    // TODO-CASE A certificate that the context does not trust is refused before any request.
    @Test
    void anUntrustedCertificateIsRefused(@TempDir Path folder) throws Exception {
        try (TlsStandIn selfSigned = new TlsStandIn(folder, List.of("dns:" + HOST), _ -> new TlsStandIn.Reply(200, "{}"))) {
            URI uri = URI.create("https://" + HOST + ":" + selfSigned.port() + "/a");

            SSLHandshakeException refused = assertThrows(SSLHandshakeException.class, () -> get(uri, 1024));

            assertInstanceOf(CertPathBuilderException.class, rootCause(refused));
            assertTrue(selfSigned.received.isEmpty());
        }
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    // TODO-CASE The resolver of a request answers its host only, and a request needs a host, an address and positive limits.
    @Test
    void answersOnlyItsHost() throws UnknownHostException {
        PinnedHttpGet.PinnedAddresses pinned = new PinnedHttpGet.PinnedAddresses(HOST, LOOPBACK);
        PinnedHttpGet client = new PinnedHttpGet(PinnedHttpGetTest::jvmDefault);

        assertArrayEquals(new InetAddress[] {InetAddress.getLoopbackAddress()}, pinned.resolve("SERVER.invalid"));
        assertEquals("other.invalid", assertThrows(UnknownHostException.class, () -> pinned.resolve("other.invalid")).getMessage());
        assertEquals("no address to connect to",
                assertThrows(IllegalArgumentException.class, () -> new PinnedHttpGet.PinnedAddresses(HOST, List.of())).getMessage());
        assertThrows(IllegalArgumentException.class, () -> client.get(URI.create("mailto:a@b.invalid"), LOOPBACK, Map.of(), UNREACHED, 1));
        assertThrows(IllegalArgumentException.class, () -> client.get(URI.create("http://" + HOST + "/"), LOOPBACK, Map.of(), Duration.ZERO, 1));
        assertThrows(IllegalArgumentException.class, () -> client.get(URI.create("http://" + HOST + "/"), LOOPBACK, Map.of(), UNREACHED, -1));
    }
}
