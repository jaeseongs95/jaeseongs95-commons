// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** The limits the filter can be made with, and that the largest of them works. */
@VeridgerKind("UNIT")
class BodyGuardFilterLimitTest {
    private static final long LARGEST = Integer.MAX_VALUE - 9;

    private static BodyGuardFilter filter(long limit) {
        return new BodyGuardFilter(limit, Set.of(), (_, _, _, reason) -> {
            throw new AssertionError("refused: " + reason);
        });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0008")
    void onlyALimitWhoseBodyFitsOneArrayIsAccepted() throws Exception {
        for (long outside : new long[] {-1, LARGEST + 1, Long.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> filter(outside), "limit " + outside);
        }
        assertDoesNotThrow(() -> filter(0));

        byte[] body = "[1]".getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType("application/json");
        request.setContent(body);
        MockFilterChain chain = new MockFilterChain();

        filter(LARGEST).doFilter(request, new MockHttpServletResponse(), chain);

        HttpServletRequest forwarded = assertInstanceOf(HttpServletRequest.class, chain.getRequest());
        assertArrayEquals(body, forwarded.getInputStream().readAllBytes());
    }
}
