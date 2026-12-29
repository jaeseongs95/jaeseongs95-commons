// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Which bodies pass the filter, which are refused and with what, and what a later reader of an accepted chunked body gets. */
class BodyGuardFilterTest {
    private static final int LIMIT = 8;

    private final List<HttpStatusCode> statuses = new ArrayList<>();
    private final List<BodyGuardFilter.Reason> reasons = new ArrayList<>();
    private final BodyGuardFilter filter = new BodyGuardFilter(LIMIT, Set.of("/upload"), (_, _, status, reason) -> {
        statuses.add(status);
        reasons.add(reason);
    });

    private static MockHttpServletRequest post(String uri, String contentType, byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setContentType(contentType);
        request.setContent(body);
        return request;
    }

    /** A request whose length is not declared, as a chunked one arrives. */
    private static MockHttpServletRequest chunked(byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType("application/json");
        request.setContent(body);
        request.addHeader("Transfer-Encoding", "chunked");
        return request;
    }

    /** The request that reached the rest of the chain, or null. */
    private HttpServletRequest passed(HttpServletRequest request, MockHttpServletResponse response) throws ServletException, IOException {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return (HttpServletRequest) chain.getRequest();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"text/plain", "application/xml", "application/json; charset=ISO-8859-1", "not a media type", "application/json; charset=no-such-charset"})
    void aBodyThatIsNotUtf8JsonIsRefusedAsUnsupportedAndTheConnectionIsClosed(String contentType) throws ServletException, IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertNull(passed(post("/api", contentType, new byte[] {'1'}), response));

        assertEquals(List.of(BodyGuardFilter.Reason.CONTENT_TYPE_NOT_JSON), reasons);
        assertEquals(415, statuses.getFirst().value());
        assertEquals("close", response.getHeader("Connection"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "application/json; charset=utf-8", "APPLICATION/JSON;charset=UTF-8"})
    void aUtf8JsonBodyAtTheLimitPassesUnchanged(String contentType) throws ServletException, IOException {
        MockHttpServletRequest request = post("/api", contentType, new byte[LIMIT]);

        assertSame(request, passed(request, new MockHttpServletResponse()));
        assertTrue(reasons.isEmpty());
    }

    @Test
    void aDeclaredLengthOverTheLimitIsRefusedAsTooLarge() throws ServletException, IOException {
        assertNull(passed(post("/api", "application/json", new byte[LIMIT + 1]), new MockHttpServletResponse()));

        assertEquals(413, statuses.getFirst().value());
        assertEquals(List.of(BodyGuardFilter.Reason.BODY_TOO_LARGE), reasons);
    }

    @Test
    void aRequestWithoutABodyNeedsNoContentType() throws ServletException, IOException {
        // The mock declares no length for it, so the filter reads it to see that there is no body.
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api");

        HttpServletRequest forwarded = passed(request, new MockHttpServletResponse());

        assertEquals(0, forwarded.getContentLengthLong());
        assertEquals(-1, forwarded.getInputStream().read());
        assertTrue(reasons.isEmpty());
    }

    @Test
    void onlyTheExactUnguardedPathSkipsTheCheck() throws ServletException, IOException {
        MockHttpServletRequest upload = post("/upload", "text/plain", new byte[LIMIT + 1]);

        assertSame(upload, passed(upload, new MockHttpServletResponse()));
        assertNull(passed(post("/upload/other", "text/plain", new byte[LIMIT + 1]), new MockHttpServletResponse()));
        assertNull(passed(post("/Upload", "text/plain", new byte[LIMIT + 1]), new MockHttpServletResponse()));
        assertEquals(2, reasons.size());
    }

    @Test
    void anAcceptedChunkedBodyIsReadOnceAndGivenOnWithItsLength() throws ServletException, IOException {
        byte[] body = "\"한\"".getBytes(StandardCharsets.UTF_8);

        HttpServletRequest forwarded = passed(chunked(body), new MockHttpServletResponse());

        assertEquals(body.length, forwarded.getContentLength());
        assertEquals(body.length, forwarded.getContentLengthLong());
        ServletInputStream stream = forwarded.getInputStream();
        assertFalse(stream.isFinished());
        assertTrue(stream.isReady());
        assertEquals('"', stream.read());
        byte[] rest = new byte[body.length];
        assertEquals(body.length - 1, stream.read(rest, 0, rest.length));
        assertTrue(stream.isFinished());
        assertEquals(-1, stream.read());
        assertThrows(UnsupportedOperationException.class, () -> stream.setReadListener(null));
        assertEquals("\"한\"", forwarded.getReader().readLine(), "a reader starts from the first byte and reads UTF-8");
        assertArrayEquals(body, forwarded.getInputStream().readAllBytes());
    }

    @Test
    void aChunkedBodyOfExactlyTheLimitPasses() throws ServletException, IOException {
        HttpServletRequest forwarded = passed(chunked(new byte[LIMIT]), new MockHttpServletResponse());

        assertEquals(LIMIT, forwarded.getContentLengthLong());
        assertTrue(reasons.isEmpty());
    }
}
