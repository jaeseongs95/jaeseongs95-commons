// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatusCode;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** A body with neither Content-Length nor Transfer-Encoding, as HTTP/2 may send it, is checked like any other. */
@VeridgerKind("SEC")
class BodyGuardFilterUndeclaredLengthTest {
    private static final int LIMIT = 8;

    private final List<HttpStatusCode> statuses = new ArrayList<>();
    private final List<BodyGuardFilter.Reason> reasons = new ArrayList<>();
    private final BodyGuardFilter filter = new BodyGuardFilter(LIMIT, Set.of(), (_, _, status, reason) -> {
        statuses.add(status);
        reasons.add(reason);
    });

    /** The request that reached the rest of the chain, or null. */
    private HttpServletRequest passed(String contentType, byte[] body) throws ServletException, IOException {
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

    @Test
    @VeridgerCase("CF-TC-SEC-0005")
    void aBodyOfUndeclaredLengthWithoutTransferEncodingIsChecked() throws ServletException, IOException {
        assertNull(passed("application/json", new byte[LIMIT + 1]));
        assertNull(passed("text/plain", new byte[] {'1'}));
        assertEquals(List.of(BodyGuardFilter.Reason.BODY_TOO_LARGE, BodyGuardFilter.Reason.CONTENT_TYPE_NOT_JSON), reasons);
        assertEquals(List.of(413, 415), statuses.stream().map(HttpStatusCode::value).toList());

        byte[] json = "[1,2]".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(json, passed("application/json", json).getInputStream().readAllBytes());
        assertEquals(0, passed(null, new byte[0]).getInputStream().readAllBytes().length);
        assertEquals(2, reasons.size(), "neither the body within the limit nor the empty one is refused");
    }
}
