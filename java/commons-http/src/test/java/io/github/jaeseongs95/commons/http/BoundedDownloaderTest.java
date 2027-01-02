// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.http.DownloadException.Reason;
import io.github.jaeseongs95.commons.test.StubHttpClient;
import org.veridger.adapter.junit5.VeridgerKind;

/** Downloads with checked redirects, a size limit and one time limit. */
@VeridgerKind("SEC")
@Timeout(120)
class BoundedDownloaderTest {
    private static final byte[] PAYLOAD = "release-artifact-bytes".getBytes(StandardCharsets.UTF_8);
    /** A limit that no test is meant to reach. */
    private static final Duration UNREACHED = Duration.ofMinutes(2);

    private final CountDownLatch testEnded = new CountDownLatch(1);
    private HttpServer server;
    private String base;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", exchange -> send(exchange, PAYLOAD));
        server.createContext("/empty", exchange -> send(exchange, new byte[0]));
        for (int status : new int[] {204, 404, 500}) {
            server.createContext("/status" + status, exchange -> status(exchange, status));
        }
        for (int status : new int[] {301, 302, 303, 307, 308}) {
            server.createContext("/redirect-" + status, exchange -> redirect(exchange, status, "/ok"));
        }
        server.createContext("/redirect-absolute", exchange -> redirect(exchange, 302, base + "/ok"));
        server.createContext("/redirect-other-host", exchange -> redirect(exchange, 302, "http://other.example/ok"));
        server.createContext("/redirect-userinfo", exchange -> redirect(exchange, 302, "http://user:pass@127.0.0.1/ok"));
        server.createContext("/redirect-no-location", exchange -> status(exchange, 302));
        server.createContext("/redirect-blank", exchange -> redirect(exchange, 302, "   "));
        server.createContext("/redirect-bad", exchange -> redirect(exchange, 302, "https://[::1"));
        server.createContext("/redirect-twice", exchange -> {
            exchange.getResponseHeaders().add("Location", "/ok");
            redirect(exchange, 302, "/empty");
        });
        server.createContext("/chain/", exchange -> {
            int hop = Integer.parseInt(exchange.getRequestURI().getPath().substring("/chain/".length()));
            redirect(exchange, 302, hop == 0 ? "/ok" : "/chain/" + (hop - 1));
        });
        server.createContext("/slow-chain/", this::slowRedirect);
        server.createContext("/trickle", this::trickle);
        server.createContext("/chunked", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write("0123456789abcdef".getBytes(StandardCharsets.UTF_8));
            }
        });
        server.createContext("/broken-off", exchange -> {
            exchange.sendResponseHeaders(200, PAYLOAD.length + 1L);
            exchange.getResponseBody().write(PAYLOAD);
            exchange.close();
        });
        server.createContext("/agent", exchange -> send(exchange, String.valueOf(exchange.getRequestHeaders().getFirst("User-Agent")).getBytes(StandardCharsets.UTF_8)));
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        testEnded.countDown();
        server.stop(0);
    }

    private static void send(HttpExchange exchange, byte[] body) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private static void status(HttpExchange exchange, int status) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(status, -1);
        }
    }

    private static void redirect(HttpExchange exchange, int status, String location) throws IOException {
        exchange.getResponseHeaders().add("Location", location);
        status(exchange, status);
    }

    /** One byte every 20 ms, until the client is gone or the test ends. */
    private void trickle(HttpExchange exchange) throws IOException {
        try (exchange) {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                do {
                    out.write('x');
                    out.flush();
                } while (!testEnded.await(20, TimeUnit.MILLISECONDS));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void slowRedirect(HttpExchange exchange) throws IOException {
        int hop = Integer.parseInt(exchange.getRequestURI().getPath().substring("/slow-chain/".length()));
        try (exchange) {
            if (!testEnded.await(200, TimeUnit.MILLISECONDS)) {
                redirect(exchange, 302, hop == 0 ? "/ok" : "/slow-chain/" + (hop - 1));
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    private static HttpClient direct() {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    }

    private static BoundedDownloader.Policy loopback(int maxRedirects, Duration timeout) {
        return new BoundedDownloader.Policy(Set.of("127.0.0.1"), false, maxRedirects, timeout, Map.of());
    }

    private static BoundedDownloader downloader(int maxRedirects) {
        return new BoundedDownloader(direct(), loopback(maxRedirects, UNREACHED));
    }

    private static BoundedDownloader strict(HttpClient client) {
        return new BoundedDownloader(client, new BoundedDownloader.Policy(Set.of("downloads.example"), true, 3, UNREACHED, Map.of()));
    }

    private static StubHttpClient stub(int status, Map<String, List<String>> headers, byte[] body) {
        return new StubHttpClient(_ -> new StubHttpClient.Reply(status, headers, body));
    }

    private static Reason reason(BoundedDownloader downloader, URI url, long maxBytes) {
        return assertThrows(DownloadException.class, () -> downloader.bytes(url, maxBytes)).reason();
    }

    // TODO-CASE Bytes and streams are downloaded, with the headers of the policy.
    @Test
    void downloadsBytesAndStreams() throws IOException {
        try (BoundedDownloader downloader = downloader(3)) {
            assertArrayEquals(PAYLOAD, downloader.bytes(URI.create(base + "/ok"), 128));
            assertArrayEquals(new byte[0], downloader.bytes(URI.create(base + "/empty"), 0));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            downloader.stream(URI.create(base + "/ok"), Long.MAX_VALUE, body -> body.transferTo(out));
            assertArrayEquals(PAYLOAD, out.toByteArray());
        }
        try (BoundedDownloader named = new BoundedDownloader(direct(),
                new BoundedDownloader.Policy(Set.of("127.0.0.1"), false, 0, UNREACHED, Map.of("User-Agent", "downloader-under-test")))) {
            assertEquals("downloader-under-test", new String(named.bytes(URI.create(base + "/agent"), 128), StandardCharsets.UTF_8));
        }
    }

    // TODO-CASE Redirects of every redirect status are followed, relative and absolute.
    @ParameterizedTest
    @ValueSource(strings = {"/redirect-301", "/redirect-302", "/redirect-303", "/redirect-307", "/redirect-308", "/redirect-absolute"})
    void followsAllowedRedirects(String path) throws IOException {
        try (BoundedDownloader downloader = downloader(3)) {
            assertArrayEquals(PAYLOAD, downloader.bytes(URI.create(base + path), 128));
        }
    }

    // TODO-CASE The redirect limit and every unusable redirect target are refused with their reasons.
    @Test
    void refusesRedirects() throws IOException {
        try (BoundedDownloader downloader = downloader(2)) {
            assertArrayEquals(PAYLOAD, downloader.bytes(URI.create(base + "/chain/1"), 128));
            assertEquals(Reason.TOO_MANY_REDIRECTS, reason(downloader, URI.create(base + "/chain/2"), 128));
            assertEquals(Reason.DISALLOWED_HOST, reason(downloader, URI.create(base + "/redirect-other-host"), 128));
            assertEquals(Reason.USER_INFO_FORBIDDEN, reason(downloader, URI.create(base + "/redirect-userinfo"), 128));
            for (String path : List.of("/redirect-no-location", "/redirect-blank", "/redirect-twice")) {
                assertEquals(Reason.MISSING_LOCATION, reason(downloader, URI.create(base + path), 128), path);
            }
            assertEquals(Reason.INVALID_URL, reason(downloader, URI.create(base + "/redirect-bad"), 128));
        }
        try (BoundedDownloader none = downloader(0)) {
            assertEquals(Reason.TOO_MANY_REDIRECTS, reason(none, URI.create(base + "/redirect-302"), 128));
        }
    }

    // TODO-CASE An https-only policy refuses other schemes, ports, user information, hosts and a downgrade by redirect.
    @Test
    void anHttpsOnlyPolicyRefusesEverythingElse() {
        try (BoundedDownloader downloader = strict(direct())) {
            assertEquals(Reason.INVALID_URL, reason(downloader, URI.create("/relative"), 128));
            assertEquals(Reason.INVALID_URL, reason(downloader, URI.create("mailto:someone@downloads.example"), 128));
            assertEquals(Reason.DISALLOWED_SCHEME, reason(downloader, URI.create("http://downloads.example/a.jar"), 128));
            assertEquals(Reason.DISALLOWED_SCHEME, reason(downloader, URI.create("ftp://downloads.example/a.jar"), 128));
            assertEquals(Reason.USER_INFO_FORBIDDEN, reason(downloader, URI.create("https://user:pass@downloads.example/a.jar"), 128));
            assertEquals(Reason.DISALLOWED_PORT, reason(downloader, URI.create("https://downloads.example:8443/a.jar"), 128));
            assertEquals(Reason.DISALLOWED_HOST, reason(downloader, URI.create("https://sub.downloads.example/a.jar"), 128));
            assertEquals(Reason.DISALLOWED_HOST, reason(downloader, URI.create("https:///no-host"), 128));
        }
        try (BoundedDownloader downgraded = strict(stub(302, Map.of("Location", List.of("http://downloads.example/a.jar")), new byte[0]))) {
            assertEquals(Reason.DISALLOWED_SCHEME, reason(downgraded, URI.create("https://downloads.example/a.jar"), 128));
        }
    }

    // TODO-CASE A status other than 200 is refused with the status.
    @Test
    void refusesOtherStatuses() {
        try (BoundedDownloader downloader = downloader(2)) {
            for (int status : new int[] {204, 404, 500}) {
                DownloadException refused = assertThrows(DownloadException.class, () -> downloader.bytes(URI.create(base + "/status" + status), 128));
                assertEquals(Reason.HTTP_STATUS, refused.reason());
                assertEquals(status, refused.status());
            }
        }
    }

    // TODO-CASE A Content-Length that is no number, negative, signed or contradicted is refused.
    @Test
    void refusesMalformedLengths() {
        for (List<String> values : List.of(List.of("not-a-number"), List.of("-5"), List.of("+5"), List.of("5", "6"))) {
            try (BoundedDownloader downloader = strict(stub(200, Map.of("Content-Length", values), new byte[0]))) {
                assertEquals(Reason.INVALID_CONTENT_LENGTH, reason(downloader, URI.create("https://downloads.example/a.jar"), 128), values.toString());
            }
        }
    }

    // TODO-CASE A length that the client itself cannot parse is a refusal of the header.
    @ParameterizedTest
    @ValueSource(strings = {"99999999999999999999", "9223372036854775808", "abc"})
    void refusesALengthThatTheClientCannotParse(String contentLength) throws IOException {
        try (ServerSocket raw = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            CompletableFuture<Void> answered = CompletableFuture.runAsync(() -> answerOnce(raw, contentLength));
            try (BoundedDownloader downloader = downloader(0)) {
                assertEquals(Reason.INVALID_CONTENT_LENGTH, reason(downloader, URI.create("http://127.0.0.1:" + raw.getLocalPort() + "/a.jar"), 128));
            }
            answered.join();
        }
    }

    private static void answerOnce(ServerSocket raw, String contentLength) {
        try (Socket client = raw.accept(); BufferedReader request = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))) {
            assertTrue(request.lines().takeWhile(line -> !line.isEmpty()).toList().getFirst().startsWith("GET /a.jar "));
            client.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + contentLength + "\r\n\r\nbody").getBytes(StandardCharsets.US_ASCII));
            client.getOutputStream().flush();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    // TODO-CASE The limit holds for a declared length, a chunked body and a body longer than it declared; a broken body is a failure.
    @Test
    void holdsTheSizeLimit() throws IOException {
        try (BoundedDownloader downloader = downloader(0)) {
            assertEquals(Reason.SIZE_LIMIT_EXCEEDED, reason(downloader, URI.create(base + "/ok"), 8));
            assertEquals(Reason.SIZE_LIMIT_EXCEEDED, reason(downloader, URI.create(base + "/chunked"), 8));
            assertEquals(Reason.NETWORK_ERROR, reason(downloader, URI.create(base + "/broken-off"), 128));
        }
        try (BoundedDownloader liar = strict(stub(200, Map.of("Content-Length", List.of("4")), "0123456789abcdef".getBytes(StandardCharsets.UTF_8)))) {
            assertEquals(Reason.SIZE_LIMIT_EXCEEDED, reason(liar, URI.create("https://downloads.example/a.jar"), 8));
        }
        // a declared length refuses nothing when any length is taken
        try (BoundedDownloader huge = strict(stub(200, Map.of("Content-Length", List.of("1099511627776")), PAYLOAD))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            huge.stream(URI.create("https://downloads.example/a.jar"), Long.MAX_VALUE, body -> body.transferTo(out));
            assertArrayEquals(PAYLOAD, out.toByteArray());
        }
    }

    // TODO-CASE What the sink throws reaches the caller unchanged, and a refused download never reaches the sink.
    @Test
    void theSinkKeepsItsOwnFailures() {
        IOException full = new IOException("disk full");
        try (BoundedDownloader downloader = downloader(0)) {
            assertSame(full, assertThrows(IOException.class, () -> downloader.stream(URI.create(base + "/ok"), 128, _ -> {
                throw full;
            })));
            AtomicReference<InputStream> reached = new AtomicReference<>();
            DownloadException refused = assertThrows(DownloadException.class, () -> downloader.stream(URI.create(base + "/status404"), 128, reached::set));
            assertEquals(Reason.HTTP_STATUS, refused.reason());
            assertNull(reached.get());
        }
    }

    // TODO-CASE Redirects that are each in time but not together end as a timeout.
    @Test
    void allRedirectsShareOneTime() {
        try (BoundedDownloader downloader = new BoundedDownloader(direct(), loopback(10, Duration.ofMillis(600)))) {
            assertEquals(Reason.TIMEOUT, reason(downloader, URI.create(base + "/slow-chain/8"), 10_000));
        }
    }

    // TODO-CASE A body that keeps arriving slowly ends as a timeout.
    @Test
    void aSlowBodyIsATimeout() {
        try (BoundedDownloader downloader = new BoundedDownloader(direct(), loopback(0, Duration.ofMillis(600)))) {
            assertEquals(Reason.TIMEOUT, reason(downloader, URI.create(base + "/trickle"), 1_000_000));
        }
    }

    // TODO-CASE Headers that keep arriving a little at a time end as a timeout.
    @Test
    void slowHeadersAreATimeout() throws IOException {
        try (TrickledHeaders headers = new TrickledHeaders();
                BoundedDownloader downloader = new BoundedDownloader(direct(), loopback(0, Duration.ofMillis(600)))) {
            DownloadException refused = assertThrows(DownloadException.class, () -> downloader.bytes(URI.create("http://127.0.0.1:" + headers.port() + "/a"), 128));

            assertEquals(Reason.TIMEOUT, refused.reason());
            assertInstanceOf(HttpTimeoutException.class, refused.getCause());
        }
    }

    // TODO-CASE A policy and a downloader refuse values that would allow nothing or follow redirects unchecked.
    @Test
    void refusesUnusableConfiguration() {
        Duration second = Duration.ofSeconds(1);
        assertEquals("hosts must not be empty",
                assertThrows(IllegalArgumentException.class, () -> new BoundedDownloader.Policy(Set.of(), true, 1, second, Map.of())).getMessage());
        assertEquals("hosts must not contain blank entries",
                assertThrows(IllegalArgumentException.class, () -> new BoundedDownloader.Policy(Set.of("  "), true, 1, second, Map.of())).getMessage());
        assertEquals("maxRedirects must not be negative",
                assertThrows(IllegalArgumentException.class, () -> new BoundedDownloader.Policy(Set.of("a.example"), true, -1, second, Map.of())).getMessage());
        assertEquals("timeout must be positive",
                assertThrows(IllegalArgumentException.class, () -> new BoundedDownloader.Policy(Set.of("a.example"), true, 1, Duration.ofSeconds(-1), Map.of())).getMessage());
        try (HttpClient following = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()) {
            assertEquals("the client must use Redirect.NEVER", assertThrows(IllegalArgumentException.class, () -> strict(following)).getMessage());
        }
        try (BoundedDownloader downloader = downloader(1)) {
            assertThrows(IllegalArgumentException.class, () -> downloader.bytes(URI.create(base + "/ok"), -1));
            assertThrows(IllegalArgumentException.class, () -> downloader.bytes(URI.create(base + "/ok"), Integer.MAX_VALUE));
            assertThrows(IllegalArgumentException.class, () -> downloader.stream(URI.create(base + "/ok"), -1, InputStream::close));
        }
    }
}
