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
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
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
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class HeaderTimeoutHttpClient extends HttpClient {
    private final HttpClient client;
    private final Duration headers;

    /**
     * Spring's client over this one, with no time limit of its own.
     *
     * @param connect how long a connection may take to open
     * @param headers how long the answer's headers may take to arrive
     */
    public static RestClient restClient(RestClient.Builder builder, HttpRedirects redirects, Duration connect, Duration headers) {
        HttpClient client = new JdkHttpClientBuilder().build(HttpClientSettings.defaults().withRedirects(redirects).withConnectTimeout(connect));
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(new HeaderTimeoutHttpClient(client, headers));
        // the answer is read as the server sends it, so that the size limit is of the bytes that arrived
        requests.enableCompression(false);
        return builder.requestFactory(requests).build();
    }

    private HttpRequest timed(HttpRequest request) {
        return HttpRequest.newBuilder(request, (_, _) -> true).timeout(headers).build();
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> body) throws IOException, InterruptedException {
        return client.send(timed(request), body);
    }

    @Override
    public <T> @NonNull CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> body) {
        return client.sendAsync(timed(request), body);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> body, HttpResponse.PushPromiseHandler<T> pushes) {
        return client.sendAsync(timed(request), body, pushes);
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
