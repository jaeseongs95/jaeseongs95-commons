// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

import org.junit.jupiter.api.Test;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.web.client.RestClient;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

@VeridgerKind("SEC")
class HeaderTimeoutHttpClientTest {
    private static final class StubHttpClient extends HttpClient {
        final AtomicReference<HttpRequest> lastRequest = new AtomicReference<>();
        final AtomicBoolean shutdownCalled = new AtomicBoolean();
        final AtomicBoolean shutdownNowCalled = new AtomicBoolean();
        final AtomicBoolean closeCalled = new AtomicBoolean();
        final AtomicReference<Duration> awaitedDuration = new AtomicReference<>();
        final AtomicBoolean webSocketRequested = new AtomicBoolean();
        boolean terminated;
        final SSLParameters sslParameters = new SSLParameters();

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.of(Duration.ofSeconds(3));
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NEVER;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            try {
                return SSLContext.getDefault();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public SSLParameters sslParameters() {
            return sslParameters;
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public Version version() {
            return Version.HTTP_2;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            lastRequest.set(request);
            return null;
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            lastRequest.set(request);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler,
                HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            lastRequest.set(request);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public WebSocket.Builder newWebSocketBuilder() {
            webSocketRequested.set(true);
            return null;
        }

        @Override
        public void shutdown() {
            shutdownCalled.set(true);
        }

        @Override
        public void shutdownNow() {
            shutdownNowCalled.set(true);
            terminated = true;
        }

        @Override
        public boolean awaitTermination(Duration duration) {
            awaitedDuration.set(duration);
            return terminated;
        }

        @Override
        public boolean isTerminated() {
            return terminated;
        }

        @Override
        public void close() {
            closeCalled.set(true);
            terminated = true;
        }
    }

    @Test
    void validatesNullAndNonPositiveArguments() {
        Duration ok = Duration.ofSeconds(1);
        StubHttpClient stub = new StubHttpClient();

        assertThrows(NullPointerException.class, () -> new HeaderTimeoutHttpClient(null, ok));
        assertThrows(NullPointerException.class, () -> new HeaderTimeoutHttpClient(stub, null));
        assertThrows(IllegalArgumentException.class, () -> new HeaderTimeoutHttpClient(stub, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new HeaderTimeoutHttpClient(stub, Duration.ofMillis(-1)));

        assertThrows(NullPointerException.class, () -> HeaderTimeoutHttpClient.restClient(null, HttpRedirects.DONT_FOLLOW, ok, ok));
        assertThrows(NullPointerException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), null, ok, ok));
        assertThrows(NullPointerException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, null, ok));
        assertThrows(NullPointerException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, ok, null));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ZERO, ok));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, Duration.ofMillis(-1), ok));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, ok, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> HeaderTimeoutHttpClient.restClient(RestClient.builder(), HttpRedirects.DONT_FOLLOW, ok, Duration.ofMillis(-1)));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0014")
    void stampsHeaderTimeoutAndDelegatesAllHttpClientMethods() throws Exception {
        StubHttpClient stub = new StubHttpClient();
        Duration headerTimeout = Duration.ofSeconds(7);
        HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(stub, headerTimeout);
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://example.test/data")).header("X-Test", "1").build();

        assertNull(client.send(request, HttpResponse.BodyHandlers.discarding()));
        assertEquals(Optional.of(headerTimeout), stub.lastRequest.get().timeout());
        assertEquals(Optional.of("1"), stub.lastRequest.get().headers().firstValue("X-Test"));

        stub.lastRequest.set(null);
        assertNull(client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).join());
        assertEquals(Optional.of(headerTimeout), stub.lastRequest.get().timeout());

        stub.lastRequest.set(null);
        assertNull(client.sendAsync(request, HttpResponse.BodyHandlers.discarding(), null).join());
        assertEquals(Optional.of(headerTimeout), stub.lastRequest.get().timeout());

        assertEquals(Optional.empty(), client.cookieHandler());
        assertEquals(Optional.of(Duration.ofSeconds(3)), client.connectTimeout());
        assertEquals(HttpClient.Redirect.NEVER, client.followRedirects());
        assertEquals(Optional.empty(), client.proxy());
        assertSame(stub.sslContext(), client.sslContext());
        assertSame(stub.sslParameters, client.sslParameters());
        assertEquals(Optional.empty(), client.authenticator());
        assertEquals(HttpClient.Version.HTTP_2, client.version());
        assertEquals(Optional.empty(), client.executor());

        assertNull(client.newWebSocketBuilder());
        assertTrue(stub.webSocketRequested.get());

        assertFalse(client.isTerminated());
        client.shutdown();
        assertTrue(stub.shutdownCalled.get());
        assertFalse(client.awaitTermination(Duration.ofMillis(5)));
        assertEquals(Duration.ofMillis(5), stub.awaitedDuration.get());

        client.shutdownNow();
        assertTrue(stub.shutdownNowCalled.get());
        assertTrue(client.isTerminated());
        assertTrue(client.awaitTermination(Duration.ofMillis(10)));

        client.close();
        assertTrue(stub.closeCalled.get());
    }
}
