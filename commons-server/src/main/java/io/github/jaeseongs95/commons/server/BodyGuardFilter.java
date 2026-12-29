// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The check of a request's body: a body is UTF-8 JSON and within one resource-protection limit. A body of declared length is judged by its headers, unread. A body of undeclared length
 * (chunked, or an HTTP/2 request without Content-Length, which has no Transfer-Encoding either) is judged by reading it, at most one byte past the limit. A refusal closes the
 * connection, because a refused request's body is not read to its end, and is answered by the {@link Refusals} given.
 */
@Slf4j
public final class BodyGuardFilter extends OncePerRequestFilter {
    /** Why a body was refused. */
    public enum Reason {
        CONTENT_TYPE_NOT_JSON, BODY_TOO_LARGE
    }

    /** Answers a refused request; the filter does not continue the chain after it. */
    @FunctionalInterface
    public interface Refusals {
        void refuse(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status, Reason reason);
    }

    /** The largest limit: one byte more is read, and that array must not exceed the JVM's largest, {@code Integer.MAX_VALUE - 8}. */
    private static final int MAX_LIMIT = Integer.MAX_VALUE - 9;

    private final long maxBodyBytes;
    private final Set<String> unguardedPaths;
    private final Refusals refusals;

    /**
     * @param maxBodyBytes   the largest body that is accepted, from 0 to {@code Integer.MAX_VALUE - 9}
     * @param unguardedPaths the exact request URIs that pass without this check, because each has a bounded body guard of its own
     * @param refusals       answers a refused request
     * @throws IllegalArgumentException when {@code maxBodyBytes} is outside its range
     */
    public BodyGuardFilter(long maxBodyBytes, Set<String> unguardedPaths, Refusals refusals) {
        if (maxBodyBytes < 0 || maxBodyBytes > MAX_LIMIT) {
            throw new IllegalArgumentException("maxBodyBytes must be from 0 to " + MAX_LIMIT + ": " + maxBodyBytes);
        }
        this.maxBodyBytes = maxBodyBytes;
        this.unguardedPaths = Set.copyOf(unguardedPaths);
        this.refusals = Objects.requireNonNull(refusals, "refusals");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain) throws ServletException, IOException {
        // These exact routes have their own bounded guard.
        if (unguardedPaths.contains(request.getRequestURI())) {
            chain.doFilter(request, response);
            return;
        }
        HttpServletRequest forwarded = request;
        long declared = request.getContentLengthLong();
        if (declared > 0) {
            if (!isUtf8Json(request.getContentType())) {
                reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_NOT_JSON);
                return;
            }
            if (declared > maxBodyBytes) {
                reject(request, response, HttpStatus.CONTENT_TOO_LARGE, Reason.BODY_TOO_LARGE);
                return;
            }
        } else if (declared < 0) {
            // Whether there is a body, and its size, are known only by reading it. Reading it here is what lets the answer be 413: past this
            // filter the transport maps any read failure to 400 or 500.
            byte[] body = request.getInputStream().readNBytes((int) maxBodyBytes + 1);
            if (body.length > 0) {
                if (!isUtf8Json(request.getContentType())) {
                    reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_NOT_JSON);
                    return;
                }
                if (body.length > maxBodyBytes) {
                    reject(request, response, HttpStatus.CONTENT_TOO_LARGE, Reason.BODY_TOO_LARGE);
                    return;
                }
            }
            // The stream is spent, so even an empty body is given on buffered.
            forwarded = new BufferedBodyRequest(request, body);
        }
        chain.doFilter(forwarded, response);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status, Reason reason) {
        response.setHeader("Connection", "close");
        refusals.refuse(request, response, status, reason);
    }

    private static boolean isUtf8Json(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            MediaType media = MediaType.parseMediaType(contentType);
            return media.equalsTypeAndSubtype(MediaType.APPLICATION_JSON)
                    && (media.getCharset() == null || StandardCharsets.UTF_8.equals(media.getCharset()));
        } catch (IllegalArgumentException unusable) {
            // Spring has no parse that reports a malformed media type as a value; the header is the client's input and a malformed one is a refusal.
            LOG.debug("The Content-Type header is not a media type", unusable);
            return false;
        }
    }

    /** A body of undeclared length, already read and within the limit. */
    private static final class BufferedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        BufferedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bytes = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return bytes.read();
                }

                @Override
                public int read(byte @NonNull [] target, int offset, int length) {
                    return bytes.read(target, offset, length);
                }

                @Override
                public boolean isFinished() {
                    return bytes.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("The server does not read request bodies asynchronously.");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
