// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.PushPromiseHandler;
import java.net.http.HttpResponse.ResponseInfo;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.SubmissionPublisher;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

/**
 * An {@link HttpClient} without a network: it answers every request with what {@code responder} has for its address, on the calling thread. It follows no redirect and has no
 * connection; the future of {@link #sendAsync} is complete when it is returned, and no server push is ever announced.
 */
public final class StubHttpClient extends HttpClient {

    /** What the server answers to one address. */
    @FunctionalInterface
    public interface Responder {
        /**
         * Answers one request.
         *
         * @param uri the address of the request
         * @return the answer
         * @throws IOException as a failing connection
         */
        Reply answer(URI uri) throws IOException;
    }

    /**
     * One answer of the server.
     *
     * @param status HTTP status
     * @param headers response headers
     * @param body bytes of the answer
     */
    public record Reply(int status, Map<String, List<String>> headers, byte[] body) {

        /**
         * A 200 answer without headers.
         *
         * @param body bytes of the answer
         * @return the reply
         */
        public static Reply ok(byte[] body) {
            return new Reply(HttpURLConnection.HTTP_OK, Map.of(), body);
        }
    }

    private final Responder responder;

    /**
     * Creates a client that answers with {@code responder}.
     *
     * @param responder what the server answers
     */
    public StubHttpClient(Responder responder) {
        this.responder = Objects.requireNonNull(responder, "responder");
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, BodyHandler<T> handler) throws IOException {
        Reply reply = responder.answer(request.uri());
        HttpHeaders headers = HttpHeaders.of(reply.headers(), (_, _) -> true);
        BodySubscriber<T> subscriber = handler.apply(new Info(reply.status(), headers));
        try (SubmissionPublisher<List<ByteBuffer>> publisher = new SubmissionPublisher<>(Runnable::run, 1)) {
            publisher.subscribe(subscriber);
            if (reply.body().length > 0) {
                publisher.submit(List.of(ByteBuffer.wrap(reply.body())));
            }
        }
        return new Response<>(request, reply.status(), headers, subscriber.getBody().toCompletableFuture().join());
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> handler) {
        try {
            return CompletableFuture.completedFuture(send(request, handler));
        } catch (IOException | RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> handler,
            PushPromiseHandler<T> pushPromiseHandler) {
        return sendAsync(request, handler);
    }

    @Override
    public Redirect followRedirects() {
        return Redirect.NEVER;
    }

    @Override
    public Version version() {
        return Version.HTTP_1_1;
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
        return Optional.empty();
    }

    @Override
    public Optional<Duration> connectTimeout() {
        return Optional.empty();
    }

    @Override
    public Optional<ProxySelector> proxy() {
        return Optional.empty();
    }

    @Override
    public Optional<Authenticator> authenticator() {
        return Optional.empty();
    }

    @Override
    public Optional<Executor> executor() {
        return Optional.empty();
    }

    @Override
    public SSLContext sslContext() {
        throw new UnsupportedOperationException("there is no connection");
    }

    @Override
    public SSLParameters sslParameters() {
        throw new UnsupportedOperationException("there is no connection");
    }

    private record Info(int statusCode, HttpHeaders headers) implements ResponseInfo {

        @Override
        public Version version() {
            return Version.HTTP_1_1;
        }
    }

    private record Response<T>(HttpRequest request, int statusCode, HttpHeaders headers, T body) implements HttpResponse<T> {

        @Override
        public Optional<HttpResponse<T>> previousResponse() {
            return Optional.empty();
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
            return Version.HTTP_1_1;
        }
    }
}
