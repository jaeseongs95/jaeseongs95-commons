// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.veridger.adapter.junit5.VeridgerKind;

/** A filter that takes any type: limits of declared and undeclared length, a raised limit, and the parameters of a form sent without a length. */
@VeridgerKind("UNIT")
class BodyGuardFilterFormTest {
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final int PARAMETERS = 1000;

    private final AtomicReference<BodyGuardFilter.@Nullable Reason> refused = new AtomicReference<>();
    private final AtomicReference<@Nullable String> detail = new AtomicReference<>();
    private final AtomicReference<@Nullable HttpServletRequest> passed = new AtomicReference<>();
    private final FilterChain chain = (request, _) -> passed.set((HttpServletRequest) request);
    private final BodyGuardFilter.Refusals refusals = (_, _, _, reason, text) -> {
        refused.set(reason);
        detail.set(text);
    };

    private static BodyGuardFilter.Settings any(long maxBytes) {
        return new BodyGuardFilter.Settings(maxBytes, BodyGuardFilter.ContentTypes.any(), Set.of(), PARAMETERS);
    }

    private BodyGuardFilter filter(long maxBytes) {
        return BodyGuardFilter.of(any(maxBytes), refusals);
    }

    /** A filter whose subclass uses another limit for a request. */
    private static final class Raised extends BodyGuardFilter {
        private final long raised;

        Raised(long maxBytes, long raised, Refusals refusals) {
            super(any(maxBytes), refusals);
            this.raised = raised;
        }

        @Override
        protected long limit(HttpServletRequest request) {
            return raised;
        }
    }

    private static MockHttpServletRequest unknownLength(@Nullable String contentType, byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/endpoint") {
            @Override
            public long getContentLengthLong() {
                return -1L;
            }
        };
        if (contentType != null) {
            request.setContentType(contentType);
        }
        request.setContent(body);
        return request;
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private HttpServletRequest passedRequest() {
        HttpServletRequest request = passed.get();
        assertThat(request).as("the chain was called").isNotNull();
        return request;
    }

    // TODO-CASE The parameters of a form sent without a length are those of the query followed by the decoded pairs of the body, as copies.
    @Test
    void aChunkedFormHasItsParameters() throws Exception {
        byte[] body = ascii("a=hello+world&flag&&scope=mcp%3Atools+offline_access&a=second&q=2&");
        MockHttpServletRequest request = unknownLength(FORM + "; charset=UTF-8", body);
        request.addParameter("q", "1");

        filter(256).doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest wrapped = passedRequest();
        assertThat(refused.get()).isNull();
        assertThat(wrapped.getParameter("a")).isEqualTo("hello world");
        assertThat(wrapped.getParameterValues("a")).containsExactly("hello world", "second");
        assertThat(wrapped.getParameter("flag")).isEmpty();
        assertThat(wrapped.getParameter("scope")).isEqualTo("mcp:tools offline_access");
        assertThat(wrapped.getParameterValues("q")).as("the query first, then the body").containsExactly("1", "2");
        assertThat(wrapped.getParameter("absent")).isNull();
        assertThat(wrapped.getParameterValues("absent")).isNull();
        assertThat(Collections.list(wrapped.getParameterNames())).containsExactly("q", "a", "flag", "scope");
        assertThat(wrapped.getParameterMap()).containsOnlyKeys("q", "a", "flag", "scope");
        assertThat(wrapped.getContentLength()).isEqualTo(body.length);
        assertThat(wrapped.getContentLengthLong()).isEqualTo(body.length);

        wrapped.getParameterValues("a")[0] = "changed";
        assertThat(wrapped.getParameter("a")).as("a caller cannot change the parameters").isEqualTo("hello world");
        wrapped.getParameterMap().get("a")[0] = "changed";
        assertThat(wrapped.getParameter("a")).as("nor through a value of the map").isEqualTo("hello world");
        assertThat(wrapped.getParameterMap().get("a")).containsExactly("hello world", "second");
        assertThat(wrapped.getParameterValues("a")).containsExactly("hello world", "second");
        assertThatThrownBy(() -> wrapped.getParameterMap().put("x", new String[] {"y"})).isInstanceOf(UnsupportedOperationException.class);
    }

    // TODO-CASE A form without a length holds as many parameters as allowed, counted with the query and without empty pairs; one more refuses it whole.
    @Test
    void aChunkedFormHoldsAtMostTheAllowedParameters() throws Exception {
        BodyGuardFilter filter = filter(16_384);
        String atLimit = "a=1&".repeat(PARAMETERS) + "&&";

        filter.doFilter(unknownLength(FORM, ascii(atLimit)), new MockHttpServletResponse(), chain);
        assertThat(refused.get()).isNull();
        assertThat(passedRequest().getParameterValues("a")).hasSize(PARAMETERS);

        passed.set(null);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(unknownLength(FORM, ascii(atLimit + "b=2")), response, chain);
        assertThat(passed.get()).as("one pair more").isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.FORM_INVALID);
        assertThat(response.getStatus()).as("set before the callback, which writes nothing here").isEqualTo(400);

        refused.set(null);
        MockHttpServletRequest withQuery = unknownLength(FORM, ascii(atLimit));
        withQuery.addParameter("q", "1");
        filter.doFilter(withQuery, new MockHttpServletResponse(), chain);
        assertThat(passed.get()).as("a parameter of the query and all of the body").isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.FORM_INVALID);

        refused.set(null);
        MockHttpServletRequest belowWithQuery = unknownLength(FORM, ascii("a=1&".repeat(PARAMETERS - 2)));
        belowWithQuery.addParameter("q", "1", "2");
        filter.doFilter(belowWithQuery, new MockHttpServletResponse(), chain);
        assertThat(refused.get()).isNull();
        assertThat(passedRequest().getParameterValues("q")).containsExactly("1", "2");
    }

    // TODO-CASE A JSON body without a length is handed on from memory with its length and is not read as parameters.
    @Test
    void aChunkedJsonBodyIsHandedOn() throws Exception {
        byte[] body = "{\"k\":\"v\"}".getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = unknownLength("application/json", body);
        request.addParameter("q", "1");

        filter(64).doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest wrapped = passedRequest();
        assertThat(wrapped).isNotSameAs(request);
        assertThat(wrapped.getParameterMap()).containsOnlyKeys("q");
        assertThat(wrapped.getParameter("k")).isNull();
        assertThat(wrapped.getContentLength()).isEqualTo(body.length);
        ServletInputStream stream = wrapped.getInputStream();
        assertThat(stream.isReady()).isTrue();
        assertThat(stream.isFinished()).isFalse();
        assertThat(stream.read()).isEqualTo('{');
        byte[] rest = new byte[body.length];
        assertThat(stream.read(rest, 0, rest.length)).isEqualTo(body.length - 1);
        assertThat(stream.isFinished()).isTrue();
        assertThatThrownBy(() -> stream.setReadListener(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    // TODO-CASE A body of exactly the limit passes, with or without a declared length; one byte more is refused, and a declared one is not read.
    @Test
    void theLimitHoldsForBothLengths() throws Exception {
        BodyGuardFilter filter = filter(16);

        filter.doFilter(unknownLength("application/json", new byte[16]), new MockHttpServletResponse(), chain);
        assertThat(passedRequest().getInputStream().readAllBytes()).hasSize(16);
        passed.set(null);
        filter.doFilter(unknownLength("application/json", new byte[17]), new MockHttpServletResponse(), chain);
        assertThat(passed.get()).isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.BODY_TOO_LARGE);

        refused.set(null);
        MockHttpServletRequest atLimit = new MockHttpServletRequest("POST", "/endpoint");
        atLimit.setContent(new byte[16]);
        filter.doFilter(atLimit, new MockHttpServletResponse(), chain);
        assertThat(passedRequest()).isSameAs(atLimit);
        passed.set(null);
        MockHttpServletRequest over = new MockHttpServletRequest("POST", "/endpoint");
        over.setContent(new byte[17]);
        filter.doFilter(over, new MockHttpServletResponse(), chain);
        assertThat(passed.get()).isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.BODY_TOO_LARGE);
        assertThat(over.getInputStream().readAllBytes()).as("the body was not read").hasSize(17);
    }

    // TODO-CASE A form without a length with a broken escape, an empty name or bytes that are no text is refused whole with 400.
    @ParameterizedTest
    @ValueSource(strings = {"a=%ZZ", "a=%4", "a=%", "%G1=x", "=x", "ok=1&=", "a=%FF"})
    void aMalformedChunkedFormIsRefused(String form) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(64).doFilter(unknownLength(FORM + ";charset=UTF-8", ascii(form)), response, chain);

        assertThat(passed.get()).isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.FORM_INVALID);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getHeader("Connection")).isEqualTo("close");
    }

    // TODO-CASE Only a form of a POST is decoded, as the container decodes only that: a broken escape elsewhere, or a PUT form, passes as it is.
    @Test
    void onlyAPostFormIsDecoded() throws Exception {
        filter(64).doFilter(unknownLength("text/plain", ascii("a=%ZZ")), new MockHttpServletResponse(), chain);
        assertThat(refused.get()).isNull();
        assertThat(passedRequest().getReader().readLine()).isEqualTo("a=%ZZ");

        passed.set(null);
        MockHttpServletRequest put = unknownLength(FORM, ascii("a=%ZZ"));
        put.setMethod("PUT");
        filter(64).doFilter(put, new MockHttpServletResponse(), chain);
        assertThat(refused.get()).isNull();
        assertThat(passedRequest().getParameterMap()).isEmpty();
    }

    // TODO-CASE A form is decoded with the character encoding of the request, else that of the header, else UTF-8, and text is read with it.
    @Test
    void theFormAndTheTextUseTheCharsetOfTheRequest() throws Exception {
        filter(64).doFilter(unknownLength(FORM + "; charset=ISO-8859-1", ascii("name=caf%E9")), new MockHttpServletResponse(), chain);
        assertThat(passedRequest().getParameter("name")).isEqualTo("café");

        filter(64).doFilter(unknownLength(FORM, ascii("name=caf%C3%A9")), new MockHttpServletResponse(), chain);
        assertThat(passedRequest().getParameter("name")).isEqualTo("café");

        MockHttpServletRequest encoded = unknownLength(FORM, ascii("name=caf%E9"));
        encoded.setCharacterEncoding("ISO-8859-1");
        filter(64).doFilter(encoded, new MockHttpServletResponse(), chain);
        assertThat(passedRequest().getParameter("name")).isEqualTo("café");

        filter(64).doFilter(unknownLength("text/plain; charset=ISO-8859-1", "café".getBytes(StandardCharsets.ISO_8859_1)), new MockHttpServletResponse(), chain);
        assertThat(passedRequest().getReader().readLine()).isEqualTo("café");
    }

    // TODO-CASE With any type, a Content-Type or a charset that cannot be read is refused before the chain, body or not, and the refusal says which.
    @ParameterizedTest
    @ValueSource(strings = {"not a media type", "application/json; charset=bad!name", "application/json; charset=X-UNKNOWN-999"})
    void anUnreadableContentTypeIsRefused(String contentType) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/endpoint");
        request.addHeader("Content-Type", contentType);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(64).doFilter(request, response, chain);

        assertThat(passed.get()).isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.CONTENT_TYPE_UNREADABLE);
        assertThat(response.getStatus()).isEqualTo(415);
    }

    // TODO-CASE A character encoding the application set that the runtime does not have is refused with its name.
    @Test
    void anUnknownCharacterEncodingIsNamed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/endpoint") {
            @Override
            public String getCharacterEncoding() {
                return "X-UNKNOWN-999";
            }
        };
        request.addHeader("Content-Type", "application/json");

        filter(64).doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.CHARSET_UNSUPPORTED);
        assertThat(detail.get()).contains("X-UNKNOWN-999");
    }

    // TODO-CASE A multipart body without a length is refused rather than handed on without its parts; one with a length passes.
    @Test
    void aChunkedMultipartBodyIsRefused() throws Exception {
        String type = MediaType.MULTIPART_FORM_DATA_VALUE + "; boundary=x";

        filter(64).doFilter(unknownLength(type, ascii("--x--")), new MockHttpServletResponse(), chain);
        assertThat(passed.get()).isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.CONTENT_TYPE_NOT_ACCEPTED);

        MockHttpServletRequest declared = new MockHttpServletRequest("POST", "/endpoint");
        declared.setContentType(type);
        declared.setContent(ascii("--x--"));
        filter(64).doFilter(declared, new MockHttpServletResponse(), chain);
        assertThat(passedRequest()).isSameAs(declared);
    }

    // TODO-CASE A raised limit holds for a declared and an undeclared length.
    @Test
    void aRaisedLimitHolds() throws Exception {
        BodyGuardFilter filter = new Raised(8, 16, refusals);

        filter.doFilter(unknownLength("application/json", new byte[16]), new MockHttpServletResponse(), chain);
        assertThat(passedRequest().getContentLength()).isEqualTo(16);

        passed.set(null);
        MockHttpServletRequest declared = new MockHttpServletRequest("POST", "/endpoint");
        declared.setContent(new byte[12]);
        filter.doFilter(declared, new MockHttpServletResponse(), chain);
        assertThat(passedRequest()).isSameAs(declared);

        passed.set(null);
        filter.doFilter(unknownLength("application/json", new byte[17]), new MockHttpServletResponse(), chain);
        assertThat(passed.get()).isNull();
        assertThat(refused.get()).isEqualTo(BodyGuardFilter.Reason.BODY_TOO_LARGE);
    }

    // TODO-CASE A limit of a request below the configured one or above the largest is a fault of the server, not a request.
    @ParameterizedTest
    @ValueSource(longs = {4L, BodyGuardFilter.MAX_LIMIT + 1})
    void aRaisedLimitOutOfRangeIsAFault(long raised) {
        BodyGuardFilter filter = new Raised(8, raised, refusals);

        assertThatThrownBy(() -> filter.doFilter(unknownLength("application/json", new byte[9]), new MockHttpServletResponse(), chain))
                .isInstanceOf(IllegalStateException.class);
        assertThat(passed.get()).isNull();
    }

    // TODO-CASE A configured limit outside the usable range is refused when the settings are made, and the bounds are accepted.
    @Test
    void theRangeOfALimit() {
        for (long outside : new long[] {Long.MIN_VALUE, -1L, BodyGuardFilter.MAX_LIMIT + 1, 3L * 1024 * 1024 * 1024, Long.MAX_VALUE}) {
            assertThat(BodyGuardFilter.isUsableLimit(outside)).isFalse();
            assertThatThrownBy(() -> any(outside)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(Long.toString(outside));
        }
        assertThat(BodyGuardFilter.isUsableLimit(BodyGuardFilter.MIN_LIMIT)).isTrue();
        assertThat(BodyGuardFilter.isUsableLimit(BodyGuardFilter.MAX_LIMIT)).isTrue();
        assertThat(BodyGuardFilter.MAX_LIMIT).isEqualTo(Integer.MAX_VALUE - 9L);
    }
}
