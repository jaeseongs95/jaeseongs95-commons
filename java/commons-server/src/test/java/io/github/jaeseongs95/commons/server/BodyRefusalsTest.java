// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class BodyRefusalsTest {
    private static final class TooLarge extends Exception {
        @Serial
        private static final long serialVersionUID = 1L;
    }

    private final List<Exception> resolved = new ArrayList<>();
    private final HandlerExceptionResolver errors = (_, _, handler, refusal) -> {
        assertThat(handler).isNull();
        resolved.add(refusal);
        return null;
    };

    // TODO-CASE A body over its limit is refused with the exception the application makes for it.
    @Test
    void aBodyOverTheLimitIsTheExceptionOfTheApplication() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/endpoint");
        request.setContentType("application/json");
        request.setContent(new byte[9]);

        MockHttpServletResponse response = refuse(request);

        assertThat(resolved).singleElement().isInstanceOf(TooLarge.class);
        assertThat(response.getStatus()).isEqualTo(413);
    }

    // TODO-CASE A Content-Type or charset that cannot be read and a type that is not accepted are refused as an unsupported media type that says which.
    @Test
    void anUnusableTypeIsAnUnsupportedMediaType() throws Exception {
        MockHttpServletRequest unreadable = new MockHttpServletRequest("POST", "/endpoint");
        unreadable.setContentType("not a type");
        unreadable.setContent(new byte[1]);
        MockHttpServletRequest charset = new MockHttpServletRequest("POST", "/endpoint") {
            @Override
            public String getCharacterEncoding() {
                return "no-such-charset";
            }
        };
        charset.setContent(new byte[1]);
        MockHttpServletRequest other = new MockHttpServletRequest("POST", "/endpoint");
        other.setContentType("text/plain");
        other.setContent(new byte[1]);

        refuse(unreadable, BodyGuardFilter.ContentTypes.any());
        refuse(charset, BodyGuardFilter.ContentTypes.any());
        refuse(other, BodyGuardFilter.ContentTypes.utf8Json());

        assertThat(resolved).hasSize(3).allSatisfy(refusal -> assertThat(refusal).isInstanceOf(HttpMediaTypeNotSupportedException.class));
        assertThat(resolved.get(0).getMessage()).startsWith("Invalid Content-Type: ").contains("not a type");
        assertThat(resolved.get(1).getMessage()).startsWith("Unsupported character encoding: ").contains("no-such-charset");
        assertThat(resolved.get(2).getMessage()).isNull();
    }

    // TODO-CASE An invalid form of undeclared length is refused as a bad request.
    @Test
    void anInvalidFormIsABadRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/endpoint") {
            @Override
            public int getContentLength() {
                return -1;
            }

            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType("application/x-www-form-urlencoded");
        request.setContent("a=%ZZ".getBytes(StandardCharsets.US_ASCII));

        refuse(request, BodyGuardFilter.ContentTypes.any());

        assertThat(resolved).singleElement().isInstanceOfSatisfying(ErrorResponseException.class,
                refusal -> assertThat(refusal.getStatusCode().value()).isEqualTo(400));
    }

    // TODO-CASE Refusals are not made without a resolver or without the exception of a large body.
    @Test
    void bothPartsAreNeeded() {
        assertThatThrownBy(() -> BodyRefusals.resolving(nullValue(), TooLarge::new)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BodyRefusals.resolving(errors, nullValue())).isInstanceOf(NullPointerException.class);
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    private MockHttpServletResponse refuse(MockHttpServletRequest request) throws Exception {
        return refuse(request, BodyGuardFilter.ContentTypes.utf8Json());
    }

    private MockHttpServletResponse refuse(MockHttpServletRequest request, BodyGuardFilter.ContentTypes accepted) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        BodyGuardFilter.of(new BodyGuardFilter.Settings(8, accepted, Set.of(), 10), BodyRefusals.resolving(errors, TooLarge::new))
                .doFilter(request, response, new MockFilterChain());
        return response;
    }
}
