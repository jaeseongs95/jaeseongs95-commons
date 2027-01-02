// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Vector;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class HeaderTimeoutHttpClientTest {
    private static final class StubHttpClient extends HttpClient {
        final AtomicReference<@Nullable HttpRequest> lastRequest = new AtomicReference<>();
        final AtomicBoolean shutdownCalled = new AtomicBoolean();
        final AtomicBoolean shutdownNowCalled = new AtomicBoolean();
        final AtomicBoolean closeCalled = new AtomicBoolean();
        final AtomicReference<@Nullable Duration> awaitedDuration = new AtomicReference<>();
        final AtomicBoolean webSocketRequested = new AtomicBoolean();
        boolean terminated;
        final SSLParameters sslParameters = new SSLParameters();

        /** The request that reached this client. */
        HttpRequest sent() {
            return Objects.requireNonNull(lastRequest.get(), "no request was sent");
        }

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

        private static <T> HttpResponse<T> stubResponse(HttpRequest request) {
            return new HttpResponse<>() {
                @Override
                public int statusCode() {
                    return 200;
                }

                @Override
                public HttpRequest request() {
                    return request;
                }

                @Override
                public Optional<HttpResponse<T>> previousResponse() {
                    return Optional.empty();
                }

                @Override
                public HttpHeaders headers() {
                    return HttpHeaders.of(Map.of(), (_, _) -> true);
                }

                @Override
                public T body() {
                    return nullValue();
                }

                @Override
                public Optional<SSLSession> sslSession() {
                    return Optional.empty();
                }

                @Override
                public URI uri() {
                    return request.uri();
                }

                @Override
                public Version version() {
                    return Version.HTTP_2;
                }
            };
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            lastRequest.set(request);
            return stubResponse(request);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            lastRequest.set(request);
            return CompletableFuture.completedFuture(stubResponse(request));
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler,
                HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            lastRequest.set(request);
            return CompletableFuture.completedFuture(stubResponse(request));
        }

        private final WebSocket.Builder webSocketBuilder = (WebSocket.Builder) java.lang.reflect.Proxy.newProxyInstance(
                WebSocket.Builder.class.getClassLoader(),
                new Class<?>[] {WebSocket.Builder.class},
                (proxy, method, methodArgs) -> switch (method.getName()) {
                    case "equals" -> methodArgs != null && methodArgs.length == 1 && proxy == methodArgs[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "stub-ws-builder";
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        @Override
        public WebSocket.Builder newWebSocketBuilder() {
            webSocketRequested.set(true);
            return webSocketBuilder;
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

    /** A null where the signature forbids it: growing a vector fills the new slot with null. */
    private static <T> T nullValue() {
        Vector<T> slot = new Vector<>();
        slot.setSize(1);
        return slot.getFirst();
    }

    // TODO-CASE A request whose headers do not arrive in time fails with a timeout and its exchange is cancelled.
    @Test
    void lateHeadersFailTheRequestAndCancelTheExchange() {
        AsyncStubClient silent = new AsyncStubClient(null);
        try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(silent, Duration.ofMillis(50))) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://example.test/data")).build();

            assertThrows(HttpTimeoutException.class, () -> client.send(request, HttpResponse.BodyHandlers.discarding()));
            assertTrue(silent.answers.getFirst().isCancelled());
        }
    }

    // TODO-CASE An interrupted wait, or a cancelled answer, cancels the exchange.
    @Test
    void whoStopsWaitingCancelsTheExchange() {
        AsyncStubClient silent = new AsyncStubClient(null);
        try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(silent, Duration.ofDays(1))) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://example.test/data")).build();

            client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).cancel(true);
            assertTrue(silent.answers.getFirst().isCancelled());

            Thread.currentThread().interrupt();
            assertThrows(InterruptedException.class, () -> client.send(request, HttpResponse.BodyHandlers.discarding()));
            assertTrue(silent.answers.getLast().isCancelled());
        } finally {
            // the interrupted send consumed the flag, so none reaches the next test
            assertFalse(Thread.interrupted());
        }
    }

    // TODO-CASE Once the headers have arrived, the time for them no longer ends the exchange, whose body may take longer.
    @Test
    void theHeaderTimeDoesNotEndABody() {
        AsyncStubClient stalling = new AsyncStubClient(null);
        stalling.headersArrive = true;
        try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(stalling, Duration.ofMillis(50))) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://example.test/data")).build();
            CompletableFuture<HttpResponse<Void>> answer = client.sendAsync(request, HttpResponse.BodyHandlers.discarding());

            assertThrows(TimeoutException.class, () -> answer.get(300, TimeUnit.MILLISECONDS));
            IOException broken = new IOException("the body broke off");
            stalling.answers.getFirst().completeExceptionally(broken);
            assertSame(broken, assertThrows(ExecutionException.class, answer::get).getCause());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0172")
    void validatesNullAndNonPositiveArguments() {
        Duration ok = Duration.ofSeconds(1);
        try (StubHttpClient stub = new StubHttpClient()) {
            assertThrows(NullPointerException.class, () -> {
                try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(nullValue(), ok)) {
                    fail("expected NullPointerException, got " + client);
                }
            });
            assertThrows(NullPointerException.class, () -> {
                try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(stub, nullValue())) {
                    fail("expected NullPointerException, got " + client);
                }
            });
            assertThrows(IllegalArgumentException.class, () -> {
                try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(stub, Duration.ZERO)) {
                    fail("expected IllegalArgumentException, got " + client);
                }
            });
            assertThrows(IllegalArgumentException.class, () -> {
                try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(stub, Duration.ofMillis(-1))) {
                    fail("expected IllegalArgumentException, got " + client);
                }
            });
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0014")
    void delegatesAllHttpClientMethodsAndPutsNoTimeoutOnARequest() throws Exception {
        Duration headerTimeout = Duration.ofSeconds(7);
        try (StubHttpClient stub = new StubHttpClient()) {
            try (HeaderTimeoutHttpClient client = new HeaderTimeoutHttpClient(stub, headerTimeout)) {
                HttpRequest request = HttpRequest.newBuilder(URI.create("https://example.test/data")).header("Accept-Language", "en").build();

                HttpResponse<Void> syncResponse = client.send(request, HttpResponse.BodyHandlers.discarding());
                assertEquals(200, syncResponse.statusCode());
                assertSame(stub.sent(), syncResponse.request());
                assertEquals(Optional.empty(), stub.sent().timeout(), "a request timeout would cover the body too");
                assertEquals(Optional.of("en"), stub.sent().headers().firstValue("Accept-Language"));

                stub.lastRequest.set(null);
                HttpResponse<Void> asyncResponse = client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).join();
                assertEquals(200, asyncResponse.statusCode());
                assertSame(stub.sent(), asyncResponse.request());
                assertEquals(Optional.empty(), stub.sent().timeout());

                stub.lastRequest.set(null);
                HttpResponse<Void> pushResponse = client.sendAsync(request, HttpResponse.BodyHandlers.discarding(), nullValue()).join();
                assertEquals(200, pushResponse.statusCode());
                assertSame(stub.sent(), pushResponse.request());
                assertEquals(Optional.empty(), stub.sent().timeout());

                assertEquals(Optional.empty(), client.cookieHandler());
                assertEquals(Optional.of(Duration.ofSeconds(3)), client.connectTimeout());
                assertEquals(HttpClient.Redirect.NEVER, client.followRedirects());
                assertEquals(Optional.empty(), client.proxy());
                assertSame(stub.sslContext(), client.sslContext());
                assertSame(stub.sslParameters, client.sslParameters());
                assertEquals(Optional.empty(), client.authenticator());
                assertEquals(HttpClient.Version.HTTP_2, client.version());
                assertEquals(Optional.empty(), client.executor());

                assertSame(stub.webSocketBuilder, client.newWebSocketBuilder());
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
            }
            assertTrue(stub.closeCalled.get());
        }
    }
}
