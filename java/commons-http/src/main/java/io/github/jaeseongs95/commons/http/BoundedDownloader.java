// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.http.DownloadException.Reason;

/**
 * Downloads over {@link HttpClient} with every redirect checked before it is followed and one time limit for the whole download ({@link Deadline}). Every address, the first and every
 * redirect target, must match the policy: scheme, port, no user information, allowed host. What is read is bounded by the limit the caller gives. Where the bytes go is the caller's:
 * {@link #bytes} into memory, {@link #stream} to a sink such as a file.
 */
public final class BoundedDownloader implements AutoCloseable {
    private static final int OK = 200;
    private static final int HTTPS_PORT = 443;
    private static final long MAX_MEMORY_BYTES = Integer.MAX_VALUE - 8L;
    private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);

    private final HttpClient client;
    private final Policy policy;

    /**
     * What may be downloaded.
     *
     * @param hosts the hosts that may be asked; compared without regard to case
     * @param httpsOnly whether only {@code https} on port 443 is allowed; otherwise {@code http} and any port are too
     * @param maxRedirects how many redirects are followed
     * @param timeout the time of one whole download, redirects and body included
     * @param headers headers of every request
     */
    public record Policy(Set<String> hosts, boolean httpsOnly, int maxRedirects, Duration timeout, Map<String, String> headers) {
        /**
         * Checks and copies the values.
         *
         * @throws IllegalArgumentException when no host or a blank one is given, {@code maxRedirects} is negative or the timeout is not positive
         */
        public Policy {
            if (hosts.isEmpty()) {
                throw new IllegalArgumentException("hosts must not be empty");
            }
            if (hosts.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException("hosts must not contain blank entries");
            }
            hosts = hosts.stream().map(host -> host.strip().toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
            if (maxRedirects < 0) {
                throw new IllegalArgumentException("maxRedirects must not be negative");
            }
            if (timeout.isNegative() || timeout.isZero()) {
                throw new IllegalArgumentException("timeout must be positive");
            }
            headers = Map.copyOf(headers);
        }
    }

    /** Takes the body of a download. */
    @FunctionalInterface
    public interface BodySink {
        /**
         * Reads the body. A read fails with {@link DownloadException}; what else this method throws reaches the caller of {@link BoundedDownloader#stream} unchanged.
         *
         * @param body the body; this class closes it
         * @throws IOException when the body cannot be read or kept
         */
        void accept(InputStream body) throws IOException;
    }

    /**
     * Creates a downloader on {@code neverRedirect}, which {@link #close} closes: a caller that keeps the client for other uses closes the client itself and not the downloader.
     *
     * @param neverRedirect a client that follows no redirect, so that every target passes the policy before it is contacted
     * @param policy what may be downloaded
     * @throws IllegalArgumentException when the client follows redirects
     */
    public BoundedDownloader(HttpClient neverRedirect, Policy policy) {
        if (neverRedirect.followRedirects() != HttpClient.Redirect.NEVER) {
            throw new IllegalArgumentException("the client must use Redirect.NEVER");
        }
        this.client = neverRedirect;
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Downloads into memory.
     *
     * @param url what is downloaded
     * @param maxBytes the largest body that is taken
     * @return the body
     * @throws DownloadException when the download is refused or fails
     * @throws IllegalArgumentException when {@code maxBytes} is negative or more than an array holds
     */
    public byte[] bytes(URI url, long maxBytes) throws DownloadException {
        if (maxBytes < 0 || maxBytes > MAX_MEMORY_BYTES) {
            throw new IllegalArgumentException("maxBytes must be between 0 and " + MAX_MEMORY_BYTES);
        }
        try (InputStream body = open(url, maxBytes)) {
            return body.readAllBytes();
        } catch (DownloadException failure) {
            throw failure;
        } catch (IOException failure) {
            throw new DownloadException(Reason.NETWORK_ERROR, "failed to read the response", failure);
        }
    }

    /**
     * Downloads into {@code sink}.
     *
     * @param url what is downloaded
     * @param maxBytes the largest body that is taken; {@link Long#MAX_VALUE} takes any
     * @param sink what takes the body; it is not called when the download is refused
     * @throws DownloadException when the download is refused or reading it fails
     * @throws IOException what the sink throws
     * @throws IllegalArgumentException when {@code maxBytes} is negative
     */
    public void stream(URI url, long maxBytes, BodySink sink) throws IOException {
        Objects.requireNonNull(sink, "sink");
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative");
        }
        try (InputStream body = open(url, maxBytes)) {
            sink.accept(body);
        }
    }

    /** Closes the client of this downloader. */
    @Override
    public void close() {
        client.close();
    }

    private InputStream open(URI url, long maxBytes) throws DownloadException {
        Deadline deadline = Deadline.after(policy.timeout());
        URI current = url;
        for (int hop = 0;; hop++) {
            URI valid = validate(current);
            HttpResponse<InputStream> response = send(valid, deadline);
            InputStream body = response.body();
            boolean handedOn = false;
            try {
                int status = response.statusCode();
                if (REDIRECT_STATUSES.contains(status)) {
                    if (hop >= policy.maxRedirects()) {
                        throw new DownloadException(Reason.TOO_MANY_REDIRECTS, "too many redirects");
                    }
                    current = target(valid, response);
                } else if (status != OK) {
                    throw new DownloadException(Reason.HTTP_STATUS, status, "the download failed with HTTP " + status);
                } else {
                    requireAllowedLength(response, maxBytes);
                    InputStream bounded = new Body(deadline.guard(body), maxBytes);
                    handedOn = true;
                    return bounded;
                }
            } catch (DownloadException refused) {
                handedOn = true;
                closeRefused(body, refused);
                throw refused;
            } finally {
                if (!handedOn) {
                    closeRedirect(body);
                }
            }
        }
    }

    private static void closeRefused(InputStream body, DownloadException refused) {
        try {
            body.close();
        } catch (IOException closeFailure) {
            refused.addSuppressed(closeFailure);
        }
    }

    private static void closeRedirect(InputStream body) throws DownloadException {
        try {
            body.close();
        } catch (IOException closeFailure) {
            throw new DownloadException(Reason.NETWORK_ERROR, "failed to close the response", closeFailure);
        }
    }

    private HttpResponse<InputStream> send(URI valid, Deadline deadline) throws DownloadException {
        try {
            // the request is built apart, so that an IllegalArgumentException of the exchange is not one of the request
            HttpRequest.Builder builder = HttpRequest.newBuilder(valid).GET().timeout(deadline.remaining());
            policy.headers().forEach(builder::header);
            return exchange(builder.build());
        } catch (HttpTimeoutException timedOut) {
            throw timeout(timedOut);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new DownloadException(Reason.INTERRUPTED, "the download was interrupted", interrupted);
        } catch (DownloadException failure) {
            throw failure;
        } catch (IOException failure) {
            throw new DownloadException(Reason.NETWORK_ERROR, "the download failed", failure);
        }
    }

    private HttpResponse<InputStream> exchange(HttpRequest request) throws IOException, InterruptedException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IllegalArgumentException unusable) {
            // the client parses Content-Length itself and throws this unchecked for a value that is no long
            throw new DownloadException(Reason.INVALID_CONTENT_LENGTH, "the response has an invalid Content-Length header", unusable);
        }
    }

    private static DownloadException timeout(HttpTimeoutException cause) {
        return new DownloadException(Reason.TIMEOUT, "the download did not end within its time limit", cause);
    }

    private URI validate(@Nullable URI uri) throws DownloadException {
        if (uri == null || !uri.isAbsolute() || uri.isOpaque()) {
            throw new DownloadException(Reason.INVALID_URL, "the URL must be an absolute hierarchical URI");
        }
        String scheme = uri.getScheme();
        if (!("https".equalsIgnoreCase(scheme) || !policy.httpsOnly() && "http".equalsIgnoreCase(scheme))) {
            throw new DownloadException(Reason.DISALLOWED_SCHEME, "the URL scheme is not allowed");
        }
        if (uri.getRawUserInfo() != null) {
            throw new DownloadException(Reason.USER_INFO_FORBIDDEN, "the URL must not contain user information");
        }
        if (policy.httpsOnly() && uri.getPort() != -1 && uri.getPort() != HTTPS_PORT) {
            throw new DownloadException(Reason.DISALLOWED_PORT, "the URL port is not allowed");
        }
        String host = uri.getHost();
        if (host == null || !policy.hosts().contains(host.toLowerCase(Locale.ROOT))) {
            throw new DownloadException(Reason.DISALLOWED_HOST, "the host is not allowed");
        }
        return uri;
    }

    private static URI target(URI current, HttpResponse<InputStream> response) throws DownloadException {
        List<String> locations = response.headers().allValues("Location");
        if (locations.size() != 1 || locations.getFirst().isBlank()) {
            throw new DownloadException(Reason.MISSING_LOCATION, "a redirect must have exactly one non-blank Location header");
        }
        try {
            return current.resolve(URI.create(locations.getFirst().strip()));
        } catch (IllegalArgumentException invalid) {
            throw new DownloadException(Reason.INVALID_URL, "the Location header is not a URI", invalid);
        }
    }

    private static void requireAllowedLength(HttpResponse<InputStream> response, long maxBytes) throws DownloadException {
        long declared = -1L;
        for (String raw : response.headers().allValues("Content-Length")) {
            long parsed = length(raw.strip());
            if (declared != -1L && declared != parsed) {
                throw new DownloadException(Reason.INVALID_CONTENT_LENGTH, "the response has conflicting Content-Length headers");
            }
            declared = parsed;
        }
        if (declared > maxBytes) {
            throw new DownloadException(Reason.SIZE_LIMIT_EXCEEDED, "the download exceeds the maximum size");
        }
    }

    private static long length(String text) throws DownloadException {
        if (text.isEmpty() || !text.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw new DownloadException(Reason.INVALID_CONTENT_LENGTH, "the response has an invalid Content-Length header");
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException overflow) {
            throw new DownloadException(Reason.INVALID_CONTENT_LENGTH, "the response has an invalid Content-Length header", overflow);
        }
    }

    /** The body as the sink reads it: counted against the limit, and failing with the reason of this class. */
    private static final class Body extends InputStream {
        private final InputStream in;
        private long left;

        Body(InputStream in, long maxBytes) {
            this.in = in;
            this.left = maxBytes;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count;
            try {
                count = in.read(buffer, offset, length);
            } catch (HttpTimeoutException timedOut) {
                throw timeout(timedOut);
            } catch (IOException failure) {
                throw new DownloadException(Reason.NETWORK_ERROR, "failed while reading the response", failure);
            }
            if (count > left) {
                throw new DownloadException(Reason.SIZE_LIMIT_EXCEEDED, "the download exceeded the maximum size while streaming");
            }
            left -= Math.max(0, count);
            return count;
        }

        @Override
        public void close() throws DownloadException {
            try {
                in.close();
            } catch (IOException closeFailure) {
                throw new DownloadException(Reason.NETWORK_ERROR, "failed to close the response", closeFailure);
            }
        }
    }
}
