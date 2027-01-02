// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A body with neither Content-Length nor Transfer-Encoding, as HTTP/2 may send it, is checked like any other. */
@NullMarked
@VeridgerKind("SEC")
class BodyGuardFilterUndeclaredLengthTest {
    private static final int LIMIT = 8;

    private final List<HttpStatusCode> statuses = new ArrayList<>();
    private final List<BodyGuardFilter.Reason> reasons = new ArrayList<>();
    private final BodyGuardFilter filter = BodyGuardFilter.of(BodyGuardFilter.Settings.json(LIMIT), (_, _, status, reason, _) -> {
        statuses.add(status);
        reasons.add(reason);
    });

    /** The request that reached the rest of the chain, or null. */
    private @Nullable HttpServletRequest passed(@Nullable String contentType, byte[] body) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType(contentType);
        request.setContent(body);
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        return (HttpServletRequest) chain.getRequest();
    }

    private static ServletInputStream countingStream(byte[] payload, AtomicInteger bytesRead) {
        ByteArrayInputStream delegate = new ByteArrayInputStream(payload);
        return new ServletInputStream() {
            @Override
            public int read() {
                int value = delegate.read();
                if (value >= 0) {
                    bytesRead.incrementAndGet();
                }
                return value;
            }

            @Override
            public int read(byte[] target, int offset, int length) {
                int count = delegate.read(target, offset, length);
                if (count > 0) {
                    bytesRead.addAndGet(count);
                }
                return count;
            }

            @Override
            public boolean isFinished() {
                return delegate.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0005")
    void aBodyOfUndeclaredLengthWithoutTransferEncodingIsChecked() throws ServletException, IOException {
        assertNull(passed("application/json", new byte[LIMIT + 1]));
        assertNull(passed("text/plain", new byte[] {'1'}));
        assertEquals(List.of(BodyGuardFilter.Reason.BODY_TOO_LARGE, BodyGuardFilter.Reason.CONTENT_TYPE_NOT_ACCEPTED), reasons);
        assertEquals(List.of(413, 415), statuses.stream().map(HttpStatusCode::value).toList());

        byte[] json = "[1,2]".getBytes(StandardCharsets.UTF_8);
        HttpServletRequest jsonRequest = passed("application/json", json);
        assertNotNull(jsonRequest);
        assertArrayEquals(json, jsonRequest.getInputStream().readAllBytes());
        HttpServletRequest emptyRequest = passed(null, new byte[0]);
        assertNotNull(emptyRequest);
        assertEquals(0, emptyRequest.getInputStream().readAllBytes().length);
        assertEquals(2, reasons.size(), "neither the body within the limit nor the empty one is refused");
    }

    private static MockHttpServletRequest undeclaredRequest(String contentType, byte[] payload, AtomicInteger bytesRead, boolean chunked) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }

            @Override
            public ServletInputStream getInputStream() {
                return countingStream(payload, bytesRead);
            }
        };
        request.setContentType(contentType);
        if (chunked) {
            request.addHeader("Transfer-Encoding", "chunked");
        }
        return request;
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0121")
    @ValueSource(booleans = {false, true})
    void undeclaredNonJsonBodyRejects415AfterReadingOnlyOneByte(boolean chunked) throws ServletException, IOException {
        AtomicInteger bytesRead = new AtomicInteger();
        byte[] payload = "not-json-body-that-must-not-be-buffered".getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = undeclaredRequest("text/plain", payload, bytesRead, chunked);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertNull(chain.getRequest());
        assertEquals(1, bytesRead.get(), "only the first probe byte must be read before 415 rejection");
        assertEquals(List.of(415), statuses.stream().map(HttpStatusCode::value).toList());
        assertEquals(List.of(BodyGuardFilter.Reason.CONTENT_TYPE_NOT_ACCEPTED), reasons);
        assertEquals("close", response.getHeader("Connection"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0122")
    void zeroMaxBodyBytesRejectsOneByteUndeclaredJsonWith413AndAllowsEmptyBody() throws ServletException, IOException {
        List<HttpStatusCode> zeroStatuses = new ArrayList<>();
        List<BodyGuardFilter.Reason> zeroReasons = new ArrayList<>();
        BodyGuardFilter zeroFilter = BodyGuardFilter.of(BodyGuardFilter.Settings.json(0), (_, _, status, reason, _) -> {
            zeroStatuses.add(status);
            zeroReasons.add(reason);
        });

        AtomicInteger bytesRead = new AtomicInteger();
        MockHttpServletRequest nonEmpty = undeclaredRequest("application/json", "{}".getBytes(StandardCharsets.UTF_8), bytesRead, false);
        MockFilterChain rejectedChain = new MockFilterChain();
        zeroFilter.doFilter(nonEmpty, new MockHttpServletResponse(), rejectedChain);

        assertNull(rejectedChain.getRequest());
        assertEquals(1, bytesRead.get());
        assertEquals(List.of(413), zeroStatuses.stream().map(HttpStatusCode::value).toList());
        assertEquals(List.of(BodyGuardFilter.Reason.BODY_TOO_LARGE), zeroReasons);

        MockHttpServletRequest empty = new MockHttpServletRequest("POST", "/api") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        empty.setContent(new byte[0]);
        MockFilterChain emptyChain = new MockFilterChain();
        zeroFilter.doFilter(empty, new MockHttpServletResponse(), emptyChain);
        ServletRequest forwarded = emptyChain.getRequest();
        assertNotNull(forwarded);
        assertEquals(0, forwarded.getInputStream().readAllBytes().length);
    }
}
