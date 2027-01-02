// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install.health;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.http.BoundedDownloader;
import io.github.jaeseongs95.commons.http.DownloadException;

/** The probe of {@link HealthProbe#loopback} and {@link HealthProbe#over}: one checked GET without redirects ({@link BoundedDownloader}). */
final class DownloadingProbe implements HealthProbe {

    private static final String LOOPBACK = "127.0.0.1";

    private final HttpClient client;
    private final boolean ownClient;
    private final String path;
    private final int maxBodyBytes;
    private final BoundedDownloader downloader;

    DownloadingProbe(HttpClient client, boolean ownClient, String path, Duration timeout, int maxBodyBytes) {
        this.client = client;
        this.ownClient = ownClient;
        this.path = path;
        this.maxBodyBytes = maxBodyBytes;
        this.downloader = new BoundedDownloader(client,
                new BoundedDownloader.Policy(BoundedDownloader.UriRule.httpOrHttps(Set.of(LOOPBACK)), 0, timeout, timeout, Map.of()));
    }

    static void requireValid(String path, Duration timeout, int maxBodyBytes) {
        if (!path.startsWith("/")) {
            throw new IllegalArgumentException("path must start with /");
        }
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        if (maxBodyBytes <= 0) {
            throw new IllegalArgumentException("maxBodyBytes must be positive");
        }
    }

    @Override
    public ProbeResult probe(int port) throws InterruptedException {
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
        URI target = URI.create("http://" + LOOPBACK + ":" + port + path);
        // set once the answer is one to read: it tells a failure before the body from one while it is read
        AtomicReference<byte @Nullable []> body = new AtomicReference<>();
        AtomicBoolean reading = new AtomicBoolean();
        try {
            downloader.stream(target, Long.MAX_VALUE, in -> {
                reading.set(true);
                body.set(in.readNBytes(maxBodyBytes));
            });
        } catch (IOException failure) {
            // a read that an interrupt ended fails like any other and leaves the mark set
            boolean interrupted = Thread.currentThread().isInterrupted()
                    || failure instanceof DownloadException refused && refused.reason() == DownloadException.Reason.INTERRUPTED;
            if (interrupted) {
                Thread.interrupted();
                InterruptedException stopped = new InterruptedException();
                stopped.initCause(failure);
                throw stopped;
            }
            return new ProbeResult(false, reading.get() ? "unreadable response (" + kindOf(failure) + ")" : refusal(failure));
        }
        byte[] read = Objects.requireNonNull(body.get(), "the body that was read");
        return HealthProbe.isUpBody(new String(read, StandardCharsets.UTF_8)) ? new ProbeResult(true, "UP") : new ProbeResult(false, "the answer was not UP");
    }

    private static String refusal(IOException failure) {
        if (failure instanceof DownloadException refused) {
            if (refused.status() >= 0) {
                return "HTTP " + refused.status();
            }
            if (refused.reason() == DownloadException.Reason.INVALID_CONTENT_LENGTH) {
                return "invalid answer (" + kindOf(failure) + ")";
            }
        }
        return "no answer (" + kindOf(failure) + ")";
    }

    private static String kindOf(IOException failure) {
        Throwable cause = failure.getCause();
        return (cause == null ? failure : cause).getClass().getSimpleName();
    }

    @Override
    public void close() {
        if (ownClient) {
            client.close();
        }
    }
}
