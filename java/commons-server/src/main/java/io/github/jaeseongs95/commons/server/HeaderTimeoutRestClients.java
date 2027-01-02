// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;

import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.boot.http.client.JdkHttpClientBuilder;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import io.github.jaeseongs95.commons.http.HeaderTimeoutHttpClient;

/** Spring {@link RestClient}s over a {@link HeaderTimeoutHttpClient}: a time for the answer's headers and none over the whole exchange, whose body its reader bounds. */
public final class HeaderTimeoutRestClients {
    private HeaderTimeoutRestClients() {
    }

    /**
     * Builds a {@link RestClient} that asks for no compressed answer.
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
        // Both times are judged before a client is made: a refused call leaves no client behind that nothing closes.
        requirePositive("connect", connect);
        requirePositive("headers", headers);
        HttpClient client = new JdkHttpClientBuilder().build(HttpClientSettings.defaults().withRedirects(redirects).withConnectTimeout(connect));
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(new HeaderTimeoutHttpClient(client, headers));
        // the answer is read as the server sends it, so that the size limit is of the bytes that arrived
        requests.enableCompression(false);
        return builder.requestFactory(requests).build();
    }

    private static void requirePositive(String name, Duration time) {
        Objects.requireNonNull(time, name);
        if (time.isZero() || time.isNegative()) {
            throw new IllegalArgumentException(name + " must be strictly positive: " + time);
        }
    }
}
