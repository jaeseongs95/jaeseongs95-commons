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
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.http.DownloadException.Reason;

/**
 * Downloads over {@link HttpClient} with every redirect checked before it is followed. Every address, the first and every redirect target, must be an absolute hierarchical URI
 * without user information that the {@link UriRule} of the policy does not refuse. A download fails when nothing arrives for the idle time of the policy, and, only when the
 * policy gives one, when the whole of it takes longer than its total time. What is read is bounded by the limit the caller gives. Where the bytes go is the caller's:
 * {@link #bytes} into memory, {@link #stream} to a sink such as a file. The client stays the caller's to close.
 *
 * <p>The client must not set a timeout on a request that has none: from Java 26 a request timeout also covers the body, so it would end a long download that never stalls.
 */
public final class BoundedDownloader {
    private static final int OK = 200;
    private static final int HTTPS_PORT = 443;
    private static final long MAX_MEMORY_BYTES = Integer.MAX_VALUE - 8L;
    private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);
    /** The headers that identify the caller to one server, and so must not go on to the target of a redirect. */
    private static final List<String> CREDENTIAL_HEADERS = List.of("Authorization", "Proxy-Authorization", "Cookie");

    private final HttpClient client;
    private final Policy policy;

    /** Which addresses may be asked. */
    @FunctionalInterface
    public interface UriRule {
        /**
         * Judges an address, which is absolute, hierarchical and without user information.
         *
         * @param uri the first address or a redirect target
         * @return why it is refused, or empty when it may be asked
         */
        Optional<DownloadException.Reason> refuse(URI uri);

        /**
         * Only {@code https} on port 443 to these hosts.
         *
         * @param hosts the hosts that may be asked; compared without regard to case
         * @return the rule
         * @throws IllegalArgumentException when no host or a blank one is given
         */
        static UriRule https(Set<String> hosts) {
            Set<String> allowed = hostNames(hosts);
            return uri -> {
                if (!"https".equalsIgnoreCase(uri.getScheme())) {
                    return Optional.of(Reason.DISALLOWED_SCHEME);
                }
                if (uri.getPort() != -1 && uri.getPort() != HTTPS_PORT) {
                    return Optional.of(Reason.DISALLOWED_PORT);
                }
                return host(uri, allowed);
            };
        }

        /**
         * {@code http} or {@code https} on any port to these hosts.
         *
         * @param hosts the hosts that may be asked; compared without regard to case
         * @return the rule
         * @throws IllegalArgumentException when no host or a blank one is given
         */
        static UriRule httpOrHttps(Set<String> hosts) {
            Set<String> allowed = hostNames(hosts);
            return uri -> {
                if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
                    return Optional.of(Reason.DISALLOWED_SCHEME);
                }
                return host(uri, allowed);
            };
        }
    }

    private static Set<String> hostNames(Set<String> hosts) {
        if (hosts.isEmpty()) {
            throw new IllegalArgumentException("hosts must not be empty");
        }
        if (hosts.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("hosts must not contain blank entries");
        }
        return hosts.stream().map(host -> host.strip().toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    private static Optional<Reason> host(URI uri, Set<String> allowed) {
        String host = uri.getHost();
        return host != null && allowed.contains(host.toLowerCase(Locale.ROOT)) ? Optional.empty() : Optional.of(Reason.DISALLOWED_HOST);
    }

    /**
     * What may be downloaded, and how long it may take.
     *
     * @param allowed which addresses may be asked
     * @param maxRedirects how many redirects are followed
     * @param idle how long nothing may arrive: the wait for the headers of one answer, and the wait of one read of the body
     * @param total the time of one whole download, redirects and body included, or {@code null} for no such limit
     * @param headers headers of every request, on every redirect target too
     */
    public record Policy(UriRule allowed, int maxRedirects, Duration idle, @Nullable Duration total, Map<String, String> headers) {
        /**
         * Checks and copies the values.
         *
         * @throws IllegalArgumentException when {@code maxRedirects} is negative, a time is not positive or a header carries a credential ({@code Authorization},
         *         {@code Proxy-Authorization} or {@code Cookie}), which would be sent on to every redirect target
         */
        public Policy {
            Objects.requireNonNull(allowed, "allowed");
            if (maxRedirects < 0) {
                throw new IllegalArgumentException("maxRedirects must not be negative");
            }
            if (idle.isNegative() || idle.isZero()) {
                throw new IllegalArgumentException("idle must be positive");
            }
            if (total != null && (total.isNegative() || total.isZero())) {
                throw new IllegalArgumentException("total must be positive");
            }
            headers = Map.copyOf(headers);
            for (String name : headers.keySet()) {
                if (CREDENTIAL_HEADERS.stream().anyMatch(name::equalsIgnoreCase)) {
                    throw new IllegalArgumentException("headers must not carry a credential: " + name);
                }
            }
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
     * Creates a downloader on {@code neverRedirect}, which the caller keeps and closes.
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

    private InputStream open(URI url, long maxBytes) throws DownloadException {
        Duration total = policy.total();
        Deadline deadline = total == null ? Deadline.none() : Deadline.after(total);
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
                        throw new DownloadException(Reason.TOO_MANY_REDIRECTS, status, "too many redirects");
                    }
                    current = target(valid, response);
                } else if (status != OK) {
                    throw new DownloadException(Reason.HTTP_STATUS, status, "the download failed with HTTP " + status);
                } else {
                    requireAllowedLength(response, maxBytes);
                    InputStream bounded = new Body(deadline.guard(body, policy.idle()), maxBytes);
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

    /**
     * The headers of one answer, waited for at most the idle time. The wait is here and not a timeout of the request, which from Java 26 would cover the body too; only a
     * download with a total time gives the request what is left of it.
     */
    private HttpResponse<InputStream> send(URI valid, Deadline deadline) throws DownloadException {
        Duration wait = policy.idle();
        CompletableFuture<HttpResponse<InputStream>> answer;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(valid).GET();
            if (policy.total() != null) {
                Duration left = deadline.remaining();
                builder.timeout(left);
                wait = left.compareTo(wait) < 0 ? left : wait;
            }
            policy.headers().forEach(builder::header);
            answer = client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        } catch (HttpTimeoutException timedOut) {
            throw timeout(timedOut);
        }
        try {
            return answer.get(TimeUnit.NANOSECONDS.convert(wait), TimeUnit.NANOSECONDS);
        } catch (TimeoutException silent) {
            HttpTimeoutException cause = new HttpTimeoutException("no answer within " + wait);
            cause.initCause(silent);
            DownloadException failure = timeout(cause);
            abandon(answer, failure);
            throw failure;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            DownloadException failure = new DownloadException(Reason.INTERRUPTED, "the download was interrupted", interrupted);
            abandon(answer, failure);
            throw failure;
        } catch (ExecutionException failed) {
            throw failureOf(failed.getCause());
        }
    }

    /** Ends an exchange that is no longer waited for; an answer that came just now is closed. */
    private static void abandon(CompletableFuture<HttpResponse<InputStream>> answer, DownloadException failure) {
        if (!answer.cancel(true)) {
            answer.thenAccept(response -> closeRefused(response.body(), failure));
        }
    }

    private static DownloadException failureOf(Throwable cause) {
        return switch (cause) {
            // the client parses Content-Length itself and throws this unchecked for a value that is no long
            case IllegalArgumentException unusable ->
                    new DownloadException(Reason.INVALID_CONTENT_LENGTH, "the response has an invalid Content-Length header", unusable);
            case HttpTimeoutException timedOut -> timeout(timedOut);
            case RuntimeException unchecked -> throw unchecked;
            case Error fatal -> throw fatal;
            default -> new DownloadException(Reason.NETWORK_ERROR, "the download failed", cause);
        };
    }

    private static DownloadException timeout(IOException cause) {
        return new DownloadException(Reason.TIMEOUT, "the download did not end in time", cause);
    }

    private URI validate(@Nullable URI uri) throws DownloadException {
        if (uri == null || !uri.isAbsolute() || uri.isOpaque()) {
            throw new DownloadException(Reason.INVALID_URL, "the URL must be an absolute hierarchical URI");
        }
        if (uri.getRawUserInfo() != null) {
            throw new DownloadException(Reason.USER_INFO_FORBIDDEN, "the URL must not contain user information");
        }
        Optional<Reason> refused = policy.allowed().refuse(uri);
        if (refused.isPresent()) {
            throw new DownloadException(refused.get(), "the URL is not allowed: " + refused.get());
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
            } catch (HttpTimeoutException | SocketTimeoutException timedOut) {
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
