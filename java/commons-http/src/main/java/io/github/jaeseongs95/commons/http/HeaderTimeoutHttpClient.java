// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

import org.jspecify.annotations.Nullable;

/**
 * A JDK client that gives each request a time within which the answer's headers must arrive, and none for the body, which has its own time that whoever reads it keeps
 * ({@link Deadline#guard}). The sender waits for the headers itself and puts no {@link HttpRequest.Builder#timeout} on the request: from Java 26 that timeout covers the body too.
 * Spring's request factory has no setting for this either: {@code JdkClientHttpRequestFactory.setReadTimeout} runs a timer over the whole exchange. Headers that are late fail the
 * request with an {@link HttpTimeoutException} and cancel the exchange. A timeout that the request already has is left to the client that sends.
 */
public final class HeaderTimeoutHttpClient extends HttpClient {
    private final HttpClient client;
    private final Duration headers;

    /**
     * Wraps {@code client}; closing or shutting down this client does the same to it.
     *
     * @param client the client that sends
     * @param headers how long the answer's headers may take to arrive; must be strictly positive
     * @throws IllegalArgumentException when {@code headers} is zero or negative
     */
    public HeaderTimeoutHttpClient(HttpClient client, Duration headers) {
        this.client = Objects.requireNonNull(client, "client");
        this.headers = Objects.requireNonNull(headers, "headers");
        if (headers.isZero() || headers.isNegative()) {
            throw new IllegalArgumentException("headers must be strictly positive: " + headers);
        }
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> body) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<T>> answer = sendAsync(request, body);
        try {
            return answer.get();
        } catch (InterruptedException interrupted) {
            answer.cancel(true);
            throw interrupted;
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException unchecked) {
                throw unchecked;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw cause instanceof IOException io ? io : new IOException(cause);
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> body) {
        return awaitingHeaders(body, noting -> client.sendAsync(request, noting));
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> body, HttpResponse.PushPromiseHandler<T> pushes) {
        return awaitingHeaders(body, noting -> client.sendAsync(request, noting, pushes));
    }

    /** Sends with a handler that notes the arrival of the headers, which is when a body handler is asked, and cancels an exchange whose headers are late. */
    private <T> CompletableFuture<HttpResponse<T>> awaitingHeaders(HttpResponse.BodyHandler<T> body,
            Function<HttpResponse.BodyHandler<T>, CompletableFuture<HttpResponse<T>>> sender) {
        Objects.requireNonNull(body, "body");
        CompletableFuture<@Nullable Void> arrived = new CompletableFuture<>();
        CompletableFuture<HttpResponse<T>> exchange = sender.apply(info -> {
            arrived.complete(null);
            return body.apply(info);
        });
        CompletableFuture<HttpResponse<T>> answer = new CompletableFuture<>();
        exchange.whenComplete((response, failure) -> {
            arrived.complete(null);
            if (arrived.isCompletedExceptionally()) {
                answer.completeExceptionally(late());
            } else if (failure != null) {
                answer.completeExceptionally(failure);
            } else {
                answer.complete(response);
            }
        });
        arrived.orTimeout(TimeUnit.NANOSECONDS.convert(headers), TimeUnit.NANOSECONDS).whenComplete((_, overdue) -> {
            if (overdue != null) {
                // not on the timer thread, which every delayed action of the JVM shares, and not on a pool that may be full
                Thread.startVirtualThread(() -> {
                    exchange.cancel(true);
                    answer.completeExceptionally(late());
                });
            }
        });
        answer.whenComplete((_, _) -> {
            if (answer.isCancelled()) {
                exchange.cancel(true);
            }
        });
        return answer;
    }

    private HttpTimeoutException late() {
        return new HttpTimeoutException("no headers within " + headers);
    }

    @Override
    public WebSocket.Builder newWebSocketBuilder() {
        return client.newWebSocketBuilder();
    }

    @Override
    public void shutdown() {
        client.shutdown();
    }

    @Override
    public void shutdownNow() {
        client.shutdownNow();
    }

    @Override
    public boolean awaitTermination(Duration duration) throws InterruptedException {
        return client.awaitTermination(duration);
    }

    @Override
    public boolean isTerminated() {
        return client.isTerminated();
    }

    @Override
    public void close() {
        client.close();
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
        return client.cookieHandler();
    }

    @Override
    public Optional<Duration> connectTimeout() {
        return client.connectTimeout();
    }

    @Override
    public Redirect followRedirects() {
        return client.followRedirects();
    }

    @Override
    public Optional<ProxySelector> proxy() {
        return client.proxy();
    }

    @Override
    public SSLContext sslContext() {
        return client.sslContext();
    }

    @Override
    public SSLParameters sslParameters() {
        return client.sslParameters();
    }

    @Override
    public Optional<Authenticator> authenticator() {
        return client.authenticator();
    }

    @Override
    public Version version() {
        return client.version();
    }

    @Override
    public Optional<Executor> executor() {
        return client.executor();
    }
}
