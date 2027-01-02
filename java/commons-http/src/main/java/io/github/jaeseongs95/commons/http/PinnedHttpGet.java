// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.net.ssl.SSLContext;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.util.Timeout;

/**
 * One GET to the addresses of a host that the caller checked ({@link PublicAddresses}), and to no other: the host is not looked up again, so the server reached is the one that was
 * checked (the HTTP client of the JDK always looks the host up itself, so this uses Apache HttpClient, which the caller puts on its class path). TLS is verified against the host name
 * of the URI, whatever the context trusts; no redirect, retry, cookie or proxy of the system is used. The whole exchange, from connecting to the last byte, ends within its timeout,
 * also with a server that sends its headers or its body a little at a time. Which schemes are allowed is the caller's to decide.
 */
public final class PinnedHttpGet {
    private static final int OK = 200;

    /** The trust of one exchange; asked each time, so that a changed trust store of the JVM is read again. */
    private final Supplier<SSLContext> tls;
    /** What tells the time of an exchange. */
    private final LongSupplier nanoTime;

    /**
     * Makes the requests with the TLS contexts of {@code tls}.
     *
     * @param tls asked once for each request
     */
    public PinnedHttpGet(Supplier<SSLContext> tls) {
        this(tls, System::nanoTime);
    }

    PinnedHttpGet(Supplier<SSLContext> tls, LongSupplier nanoTime) {
        this.tls = Objects.requireNonNull(tls, "tls");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    /**
     * The answer to a request.
     *
     * @param status the status code
     * @param body the body of a 200 answer; empty for every other status, whose body is not read
     * @param headers the response headers, whose names are matched without regard to case
     */
    public record Response(int status, byte[] body, Map<String, List<String>> headers) {
        /** Copies the body and the headers. */
        public Response {
            body = body.clone();
            TreeMap<String, List<String>> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
            headers = Collections.unmodifiableMap(copy);
        }

        @Override
        public byte[] body() {
            return body.clone();
        }
    }

    /**
     * Sends the request.
     *
     * @param uri what is asked for; its host name is the one the certificate must name
     * @param checked the addresses of that host that may be connected to
     * @param headers request headers
     * @param timeout the time of the whole exchange; it starts once the client is built
     * @param maxBytes the largest body that is taken
     * @return the answer
     * @throws HttpTimeoutException when the exchange did not end in time
     * @throws IOException when the exchange fails or the body is larger than {@code maxBytes}
     * @throws IllegalArgumentException when the URI has no host, there is no address, the timeout is not positive or {@code maxBytes} is negative
     */
    public Response get(URI uri, List<InetAddress> checked, Map<String, String> headers, Duration timeout, int maxBytes) throws IOException {
        String host = uri.getHost();
        if (host == null) {
            throw new IllegalArgumentException("the URI has no host");
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive: " + timeout);
        }
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative: " + maxBytes);
        }
        try (CloseableHttpClient client = client(new PinnedAddresses(host, checked), timeout, checked.size())) {
            HttpGet get = new HttpGet(uri);
            headers.forEach(get::setHeader);
            Deadline deadline = Deadline.after(timeout, nanoTime);
            try (Deadline.Watch _ = deadline.onExpiry(get::abort)) {
                Response response = client.execute(get, answer -> read(get, answer, deadline, maxBytes));
                deadline.remaining();
                return response;
            } catch (IOException | IllegalStateException failure) {
                // an abort ends the exchange in whatever way the step it interrupted fails
                if (deadline.passed() && !(failure instanceof HttpTimeoutException)) {
                    throw Deadline.timedOut(failure);
                }
                throw failure;
            }
        }
    }

    private static Response read(HttpGet get, ClassicHttpResponse answer, Deadline deadline, int maxBytes) throws IOException {
        TreeMap<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Header header : answer.getHeaders()) {
            headers.merge(header.getName(), List.of(Objects.requireNonNullElse(header.getValue(), "")), PinnedHttpGet::join);
        }
        HttpEntity entity = answer.getEntity();
        if (answer.getCode() != OK || entity == null) {
            // the client reads what is left of a body to use the connection again, for as long as the server sends: the connection of an answer that is not read is dropped instead
            get.abort();
            return new Response(answer.getCode(), new byte[0], headers);
        }
        try (InputStream in = deadline.guard(entity.getContent())) {
            byte[] body = in.readNBytes(maxBytes);
            if (body.length == maxBytes && in.read() >= 0) {
                get.abort();
                throw new IOException("the response exceeded " + maxBytes + " bytes");
            }
            return new Response(OK, body, headers);
        }
    }

    private static List<String> join(List<String> first, List<String> more) {
        return Stream.concat(first.stream(), more.stream()).toList();
    }

    /** The client of one exchange. It owns its connection manager and closes it; a manager whose client cannot be built is closed here. */
    private CloseableHttpClient client(DnsResolver addresses, Duration timeout, int addressCount) {
        Timeout limit = Timeout.of(timeout);
        // each address is tried in turn: together they get the time of the exchange
        Timeout connect = Timeout.ofMilliseconds(Math.max(1, timeout.toMillis() / addressCount));
        PoolingHttpClientConnectionManager connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(addresses)
                .setTlsSocketStrategy(new DefaultClientTlsStrategy(tls.get(), HostnameVerificationPolicy.BUILTIN, null))
                .setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(connect).setSocketTimeout(limit).build())
                .build();
        boolean built = false;
        try {
            RequestConfig request = RequestConfig.custom().setRedirectsEnabled(false).setResponseTimeout(limit).build();
            CloseableHttpClient client = HttpClients.custom().setConnectionManager(connections).setDefaultRequestConfig(request).disableRedirectHandling().disableAutomaticRetries()
                    .disableCookieManagement().build();
            built = true;
            return client;
        } finally {
            if (!built) {
                connections.close();
            }
        }
    }

    /** Answers the host of one request with the addresses that were checked, and any other name with no address. */
    static final class PinnedAddresses implements DnsResolver {
        private final String host;
        private final List<InetAddress> addresses;

        PinnedAddresses(String host, List<InetAddress> addresses) {
            if (addresses.isEmpty()) {
                throw new IllegalArgumentException("no address to connect to");
            }
            this.host = host;
            this.addresses = List.copyOf(addresses);
        }

        @Override
        public InetAddress[] resolve(String name) throws UnknownHostException {
            if (!host.equalsIgnoreCase(name)) {
                throw new UnknownHostException(name);
            }
            return addresses.toArray(InetAddress[]::new);
        }

        @Override
        public String resolveCanonicalHostname(String name) throws UnknownHostException {
            resolve(name);
            return name;
        }
    }
}
