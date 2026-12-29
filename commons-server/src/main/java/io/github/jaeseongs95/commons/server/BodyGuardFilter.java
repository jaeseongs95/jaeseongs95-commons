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
 * The check of a request's body: a body is UTF-8 JSON and within one resource-protection limit; only an accepted request reads it. A refusal closes the connection, because a refused
 * request's body is not read, and is answered by the {@link Refusals} given.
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

    private final long maxBodyBytes;
    private final Set<String> unguardedPaths;
    private final Refusals refusals;

    /**
     * @param maxBodyBytes   the largest body that is accepted
     * @param unguardedPaths the exact request URIs that pass without this check, because each has a bounded body guard of its own
     * @param refusals       answers a refused request
     */
    public BodyGuardFilter(long maxBodyBytes, Set<String> unguardedPaths, Refusals refusals) {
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
        if (hasBody(request)) {
            if (!isUtf8Json(request.getContentType())) {
                reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, Reason.CONTENT_TYPE_NOT_JSON);
                return;
            }
            long declared = request.getContentLengthLong();
            if (declared > maxBodyBytes) {
                reject(request, response, HttpStatus.CONTENT_TOO_LARGE, Reason.BODY_TOO_LARGE);
                return;
            }
            if (declared < 0) {
                // A chunked body's size is known only by reading it. Reading it here is what lets the answer be 413: past this filter the
                // transport maps any read failure to 400 or 500.
                byte[] body = request.getInputStream().readNBytes(Math.toIntExact(maxBodyBytes + 1));
                if (body.length > maxBodyBytes) {
                    reject(request, response, HttpStatus.CONTENT_TOO_LARGE, Reason.BODY_TOO_LARGE);
                    return;
                }
                forwarded = new BufferedBodyRequest(request, body);
            }
        }
        chain.doFilter(forwarded, response);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatusCode status, Reason reason) {
        response.setHeader("Connection", "close");
        refusals.refuse(request, response, status, reason);
    }

    private static boolean hasBody(HttpServletRequest request) {
        return request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null;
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

    /** A chunked request's body, already read and within the limit. */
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
