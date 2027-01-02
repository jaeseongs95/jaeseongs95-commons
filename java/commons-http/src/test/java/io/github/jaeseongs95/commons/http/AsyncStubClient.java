// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.test.StubHttpClient;

/**
 * {@link StubHttpClient} for a caller of {@code sendAsync}: each exchange is answered at once by the stub, or never when there is none, and then the headers alone arrive when
 * {@link #headersArrive} says so.
 */
final class AsyncStubClient extends HttpClient {
    final List<HttpRequest> requests = new ArrayList<>();
    final List<CompletableFuture<?>> answers = new ArrayList<>();
    boolean headersArrive;
    private final @Nullable StubHttpClient stub;

    AsyncStubClient(@Nullable StubHttpClient stub) {
        this.stub = stub;
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        requests.add(request);
        CompletableFuture<HttpResponse<T>> answer = new CompletableFuture<>();
        answers.add(answer);
        if (headersArrive) {
            handler.apply(new HttpResponse.ResponseInfo() {
                @Override
                public int statusCode() {
                    return 200;
                }

                @Override
                public HttpHeaders headers() {
                    return HttpHeaders.of(Map.of(), (_, _) -> true);
                }

                @Override
                public Version version() {
                    return Version.HTTP_1_1;
                }
            });
        }
        if (stub != null) {
            try {
                answer.complete(stub.send(request, handler));
            } catch (IOException failure) {
                answer.completeExceptionally(failure);
            }
        }
        return answer;
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler, HttpResponse.PushPromiseHandler<T> pushes) {
        throw new UnsupportedOperationException("no server push");
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        throw new UnsupportedOperationException("the caller waits for sendAsync");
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
}
