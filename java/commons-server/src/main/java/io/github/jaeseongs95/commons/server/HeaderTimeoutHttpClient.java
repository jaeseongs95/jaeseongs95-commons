// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.boot.http.client.JdkHttpClientBuilder;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * A JDK client that gives each request a time within which the answer's headers must arrive ({@link HttpRequest.Builder#timeout}). Spring's request factory has no setting for
 * that: {@code JdkClientHttpRequestFactory.setReadTimeout} puts nothing on the request and runs a timer of its own over the whole exchange, the body included. The body has its own
 * time, which whoever reads it keeps ({@link BodyDeadline}).
 */
public final class HeaderTimeoutHttpClient extends HttpClient {
    private final HttpClient client;
    private final Duration headers;

    HeaderTimeoutHttpClient(HttpClient client, Duration headers) {
        this.client = Objects.requireNonNull(client, "client");
        this.headers = requirePositive(headers, "headers");
    }

    /**
     * Builds a Spring {@link RestClient} over this client with no whole-exchange read timeout of its own.
     *
     * @param builder the Spring {@link RestClient.Builder} to configure
     * @param redirects the redirect policy
     * @param connect how long a connection may take to open; must be strictly positive
     * @param headers how long the answer's headers may take to arrive; must be strictly positive
     * @return the configured {@link RestClient}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code connect} or {@code headers} is zero or negative
     */
    public static RestClient restClient(RestClient.Builder builder, HttpRedirects redirects, Duration connect, Duration headers) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(redirects, "redirects");
        requirePositive(connect, "connect");
        requirePositive(headers, "headers");
        HttpClient client = new JdkHttpClientBuilder().build(HttpClientSettings.defaults().withRedirects(redirects).withConnectTimeout(connect));
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(new HeaderTimeoutHttpClient(client, headers));
        // the answer is read as the server sends it, so that the size limit is of the bytes that arrived
        requests.enableCompression(false);
        return builder.requestFactory(requests).build();
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be strictly positive: " + value);
        }
        return value;
    }

    private HttpRequest timed(HttpRequest request) {
        return HttpRequest.newBuilder(request, (_, _) -> true).timeout(headers).build();
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> body) throws IOException, InterruptedException {
        return client.send(timed(request), body);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> body) {
        return client.sendAsync(timed(request), body);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> body, HttpResponse.PushPromiseHandler<T> pushes) {
        return client.sendAsync(timed(request), body, pushes);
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
