// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import org.veridger.adapter.junit5.VeridgerKind;

/** The client that gives the headers of an answer a time and the exchange as a whole none. */
@VeridgerKind("SEC")
class HeaderTimeoutRestClientsTest {
    /** The headers that come too late end the request, although the client has no time limit over the whole exchange. */
    // TODO-CASE Headers that do not arrive in time end the request of a client without a limit over the whole exchange.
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
            RestClient client = HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofSeconds(5), Duration.ofMillis(200));

            assertThrows(ResourceAccessException.class, () -> client.get().uri(address).retrieve().toBodilessEntity());
        } finally {
            server.stop(0);
        }
    }

    /** What the client sends and follows is what the size limit of a reader counts on: no compressed answer is asked for, and a redirect is the answer itself. */
    // TODO-CASE The client asks for no compressed answer and follows no redirect it was not told to.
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
            RestClient client = HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofSeconds(30), Duration.ofSeconds(30));

            assertEquals(302, client.get().uri(address).retrieve().toBodilessEntity().getStatusCode().value());
            assertEquals(List.of("/first null"), asked);
        } finally {
            server.stop(0);
        }
    }

    /** The body arrives after the time for the headers has passed. */
    // TODO-CASE A body that takes longer than the time for the headers is read whole.
    @Test
    @Timeout(60)
    void aBodyThatTakesLongerThanTheHeaderTimeIsReadWhole() throws IOException {
        Duration headers = Duration.ofSeconds(2);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                OutputStream body = exchange.getResponseBody();
                body.write('a');
                body.flush();
                // the pause is the thing under test: the rest comes only after the header time
                new CountDownLatch(1).await(headers.toMillis() + 500, TimeUnit.MILLISECONDS);
                body.write('b');
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            String address = UriComponentsBuilder.newInstance().scheme("http").host(server.getAddress().getAddress().getHostAddress()).port(server.getAddress().getPort()).toUriString();
            RestClient client = HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofSeconds(30), headers);

            assertEquals("ab", client.get().uri(address).retrieve().body(String.class));
        } finally {
            server.stop(0);
        }
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    // TODO-CASE A null argument or a time that is not positive is refused.
    @Test
    void refusesNullAndNonPositiveArguments() {
        Duration ok = Duration.ofSeconds(1);

        assertThrows(NullPointerException.class, () -> HeaderTimeoutRestClients.restClient(nullValue(), HttpRedirects.DONT_FOLLOW, ok, ok));
        assertThrows(NullPointerException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), nullValue(), ok, ok));
        assertThrows(NullPointerException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, nullValue(), ok));
        assertThrows(NullPointerException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, ok, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ZERO, ok));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofMillis(-1), ok));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, ok, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, ok, Duration.ofMillis(-1)));
    }

    // TODO-CASE A time that is not positive is refused by the factory itself, before it makes a client that nothing would close.
    @Test
    void aRefusedTimeMakesNoClient() {
        Duration ok = Duration.ofSeconds(1);

        for (Duration refused : List.of(Duration.ZERO, Duration.ofMillis(-1))) {
            for (Duration[] times : new Duration[][] {{refused, ok}, {ok, refused}}) {
                IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                        () -> HeaderTimeoutRestClients.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, times[0], times[1]));

                // Thrown from the factory's own check: a refusal that comes out of the client's constructor means the inner client was made first.
                assertEquals(HeaderTimeoutRestClients.class.getName(), refusal.getStackTrace()[0].getClassName());
            }
        }
    }
}
