// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which bodies pass the filter, which are refused and with what, and what a later reader of an accepted chunked body gets. */
@VeridgerKind("UNIT")
class BodyGuardFilterTest {
    private static final int LIMIT = 8;

    private final List<HttpStatusCode> statuses = new ArrayList<>();
    private final List<BodyGuardFilter.Reason> reasons = new ArrayList<>();
    private final BodyGuardFilter filter = BodyGuardFilter.of(settings(BodyGuardFilter.ContentTypes.utf8Json(), Set.of("/upload")), (_, _, status, reason, _) -> {
        statuses.add(status);
        reasons.add(reason);
    });

    private static BodyGuardFilter.Settings settings(BodyGuardFilter.ContentTypes types, Set<String> unguarded) {
        return new BodyGuardFilter.Settings(LIMIT, types, unguarded, 1000);
    }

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
    private @Nullable HttpServletRequest passed(HttpServletRequest request, MockHttpServletResponse response) throws ServletException, IOException {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return (HttpServletRequest) chain.getRequest();
    }

    /** What the chain got of a request that is to pass. */
    private HttpServletRequest forwarded(HttpServletRequest request, MockHttpServletResponse response) throws ServletException, IOException {
        return Objects.requireNonNull(passed(request, response));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0575")
    @CsvSource(nullValues = "none", value = {"none, CONTENT_TYPE_NOT_ACCEPTED", "text/plain, CONTENT_TYPE_NOT_ACCEPTED", "application/xml, CONTENT_TYPE_NOT_ACCEPTED",
            "application/json; charset=ISO-8859-1, CONTENT_TYPE_NOT_ACCEPTED", "not a media type, CONTENT_TYPE_UNREADABLE", "application/json; charset=no-such-charset, CONTENT_TYPE_UNREADABLE"})
    void aBodyThatIsNotUtf8JsonIsRefusedAsUnsupportedAndTheConnectionIsClosed(String contentType, BodyGuardFilter.Reason reason) throws ServletException, IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertNull(passed(post("/api", contentType, new byte[] {'1'}), response));

        assertEquals(List.of(reason), reasons);
        assertEquals(415, statuses.getFirst().value());
        assertEquals("close", response.getHeader("Connection"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0576")
    @ValueSource(strings = {"application/json", "application/json; charset=utf-8", "APPLICATION/JSON;charset=UTF-8"})
    void aUtf8JsonBodyAtTheLimitPassesUnchanged(String contentType) throws ServletException, IOException {
        MockHttpServletRequest request = post("/api", contentType, new byte[LIMIT]);

        assertSame(request, passed(request, new MockHttpServletResponse()));
        assertTrue(reasons.isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0577")
    void aDeclaredLengthOverTheLimitIsRefusedAsTooLarge() throws ServletException, IOException {
        assertNull(passed(post("/api", "application/json", new byte[LIMIT + 1]), new MockHttpServletResponse()));

        assertEquals(413, statuses.getFirst().value());
        assertEquals(List.of(BodyGuardFilter.Reason.BODY_TOO_LARGE), reasons);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0578")
    void aRequestWithoutABodyNeedsNoContentType() throws ServletException, IOException {
        // The mock declares no length for it, so the filter reads it to see that there is no body.
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api");

        HttpServletRequest forwarded = forwarded(request, new MockHttpServletResponse());

        assertEquals(0, forwarded.getContentLengthLong());
        assertEquals(-1, forwarded.getInputStream().read());
        assertTrue(reasons.isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0579")
    void onlyTheExactUnguardedPathSkipsTheCheck() throws ServletException, IOException {
        MockHttpServletRequest upload = post("/upload", "text/plain", new byte[LIMIT + 1]);

        assertSame(upload, passed(upload, new MockHttpServletResponse()));
        assertNull(passed(post("/upload/other", "text/plain", new byte[LIMIT + 1]), new MockHttpServletResponse()));
        assertNull(passed(post("/Upload", "text/plain", new byte[LIMIT + 1]), new MockHttpServletResponse()));
        assertEquals(2, reasons.size());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0580")
    void anAcceptedChunkedBodyIsReadOnceAndGivenOnWithItsLength() throws ServletException, IOException {
        byte[] body = "\"한\"".getBytes(StandardCharsets.UTF_8);

        HttpServletRequest forwarded = forwarded(chunked(body), new MockHttpServletResponse());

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
        assertThrows(IllegalStateException.class, forwarded::getReader, "getReader() after getInputStream() must throw IllegalStateException");
        assertSame(stream, forwarded.getInputStream(), "getInputStream() returns the same single instance");

        // Separate chunked request verified via getReader() advances to EOF and forbids getInputStream().
        HttpServletRequest readerForwarded = forwarded(chunked(body), new MockHttpServletResponse());
        var reader = readerForwarded.getReader();
        assertSame(reader, readerForwarded.getReader(), "getReader() returns the same single instance");
        assertThrows(IllegalStateException.class, readerForwarded::getInputStream, "getInputStream() after getReader() must throw IllegalStateException");
        assertEquals("\"한\"", reader.readLine(), "a reader starts from the first byte and reads UTF-8");
        assertNull(reader.readLine(), "second readLine reaches EOF");

        // Invalid or blank character encoding throws checked UnsupportedEncodingException per Servlet 6.1.
        MockHttpServletRequest badEncoding = chunked(body);
        badEncoding.setCharacterEncoding("no-such-charset");
        HttpServletRequest badEncodingForwarded = forwarded(badEncoding, new MockHttpServletResponse());
        assertThrows(java.io.UnsupportedEncodingException.class, badEncodingForwarded::getReader);

        MockHttpServletRequest blankEncoding = chunked(body);
        blankEncoding.setCharacterEncoding("   ");
        HttpServletRequest blankEncodingForwarded = forwarded(blankEncoding, new MockHttpServletResponse());
        assertThrows(java.io.UnsupportedEncodingException.class, blankEncodingForwarded::getReader);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0581")
    void aChunkedBodyOfExactlyTheLimitPasses() throws ServletException, IOException {
        HttpServletRequest forwarded = forwarded(chunked(new byte[LIMIT]), new MockHttpServletResponse());

        assertEquals(LIMIT, forwarded.getContentLengthLong());
        assertTrue(reasons.isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0582")
    void configuredMediaTypeSetAndPredicateControlAcceptedContentTypes() throws ServletException, IOException {
        assertThrows(IllegalArgumentException.class, () -> BodyGuardFilter.ContentTypes.of(Set.of()));
        assertThrows(NullPointerException.class, () -> BodyGuardFilter.ContentTypes.of(nullValue()));
        assertThrows(NullPointerException.class, () -> BodyGuardFilter.ContentTypes.matching(nullValue()));

        List<BodyGuardFilter.Reason> setReasons = new ArrayList<>();
        MediaType latin1Text = new MediaType("text", "plain", StandardCharsets.ISO_8859_1);
        BodyGuardFilter setFilter = BodyGuardFilter.of(settings(BodyGuardFilter.ContentTypes.of(Set.of(MediaType.APPLICATION_JSON, latin1Text)), Set.of()), (_, _, _, reason, _) -> setReasons.add(reason));

        MockFilterChain jsonChain = new MockFilterChain();
        setFilter.doFilter(post("/api", "application/json; charset=UTF-8", new byte[] {'{'}), new MockHttpServletResponse(), jsonChain);
        assertNotNull(jsonChain.getRequest());

        MockFilterChain jsonLatin1Chain = new MockFilterChain();
        setFilter.doFilter(post("/api", "application/json; charset=ISO-8859-1", new byte[] {'{'}), new MockHttpServletResponse(), jsonLatin1Chain);
        assertNull(jsonLatin1Chain.getRequest());

        MockFilterChain textLatin1Chain = new MockFilterChain();
        setFilter.doFilter(post("/api", "text/plain; charset=ISO-8859-1", new byte[] {'a'}), new MockHttpServletResponse(), textLatin1Chain);
        assertNotNull(textLatin1Chain.getRequest());

        MockFilterChain textNoCharsetChain = new MockFilterChain();
        setFilter.doFilter(post("/api", "text/plain", new byte[] {'a'}), new MockHttpServletResponse(), textNoCharsetChain);
        assertNull(textNoCharsetChain.getRequest());

        MockFilterChain xmlChain = new MockFilterChain();
        setFilter.doFilter(post("/api", "application/xml", new byte[] {'<'}), new MockHttpServletResponse(), xmlChain);
        assertNull(xmlChain.getRequest());
        assertEquals(3, setReasons.size());

        List<BodyGuardFilter.Reason> predicateReasons = new ArrayList<>();
        BodyGuardFilter predicateFilter = BodyGuardFilter.of(settings(BodyGuardFilter.ContentTypes.matching(media -> media.getType().equals("application") && media.getSubtype().endsWith("+json")), Set.of()),
                (_, _, _, reason, _) -> predicateReasons.add(reason));

        MockFilterChain problemJsonChain = new MockFilterChain();
        predicateFilter.doFilter(post("/api", "application/problem+json", new byte[] {'{'}), new MockHttpServletResponse(), problemJsonChain);
        assertNotNull(problemJsonChain.getRequest());

        MockFilterChain plainJsonChain = new MockFilterChain();
        predicateFilter.doFilter(post("/api", "application/json", new byte[] {'{'}), new MockHttpServletResponse(), plainJsonChain);
        assertNull(plainJsonChain.getRequest());
        assertEquals(List.of(BodyGuardFilter.Reason.CONTENT_TYPE_NOT_ACCEPTED), predicateReasons);

        // An unreadable charset inside the default predicate is still treated as a refusal, not an exception.
        MockFilterChain badCharsetChain = new MockFilterChain();
        setFilter.doFilter(post("/api", "application/json; charset=no-such-charset", new byte[] {'{'}), new MockHttpServletResponse(), badCharsetChain);
        assertNull(badCharsetChain.getRequest());

        // Undeclared-length (chunked/HTTP/2) non-UTF-8 bodies must be decoded using the request's charset.
        MockHttpServletRequest latin1Chunked = new MockHttpServletRequest("POST", "/api") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        latin1Chunked.setContentType("text/plain; charset=ISO-8859-1");
        latin1Chunked.setCharacterEncoding("ISO-8859-1");
        latin1Chunked.setContent(new byte[] {(byte) 0xE9});
        MockFilterChain latin1ChunkedChain = new MockFilterChain();
        setFilter.doFilter(latin1Chunked, new MockHttpServletResponse(), latin1ChunkedChain);
        HttpServletRequest bufferedLatin1 = (HttpServletRequest) latin1ChunkedChain.getRequest();
        assertNotNull(bufferedLatin1);
        assertEquals("é", bufferedLatin1.getReader().readLine());
        // Servlet 6.1: setCharacterEncoding after getReader() is a no-op and must not change the encoding.
        bufferedLatin1.setCharacterEncoding("US-ASCII");
        assertEquals("ISO-8859-1", bufferedLatin1.getCharacterEncoding());

        // Caller predicate bug (IllegalArgumentException) must propagate rather than being disguised as HTTP 415.
        BodyGuardFilter throwingPredicate = BodyGuardFilter.of(settings(BodyGuardFilter.ContentTypes.matching(_ -> {
            throw new IllegalArgumentException("predicate bug");
        }), Set.of()), (_, _, _, _, _) -> {
        });
        assertThrows(IllegalArgumentException.class, () -> throwingPredicate.doFilter(
                post("/api", "application/json", new byte[] {'{'}), new MockHttpServletResponse(), new MockFilterChain()));
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }
}
