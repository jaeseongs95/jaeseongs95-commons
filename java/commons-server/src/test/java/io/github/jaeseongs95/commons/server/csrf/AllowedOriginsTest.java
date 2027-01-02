// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class AllowedOriginsTest {
    private static final String ALLOWED = "http://localhost:3000";

    private static boolean granted(AllowedOrigins rule, String... origins) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        for (String origin : origins) {
            request.addHeader(HttpHeaders.ORIGIN, origin);
        }
        boolean granted = rule.authorize(() -> null, new RequestAuthorizationContext(request)).isGranted();
        assertThat(rule.allows(request)).isEqualTo(granted);
        return granted;
    }

    // TODO-CASE A request without an Origin or with one allowed origin in any letter case passes; another, an opaque or a repeated one does not.
    @Test
    void onlyNoOriginOrOneAllowedOriginPasses() {
        AllowedOrigins rule = new AllowedOrigins(List.of("HTTP://LocalHost:3000"));

        assertThat(granted(rule)).isTrue();
        assertThat(granted(rule, ALLOWED)).isTrue();
        assertThat(granted(rule, "HTTP://LOCALHOST:3000")).isTrue();
        assertThat(granted(rule, "https://evil.example")).isFalse();
        assertThat(granted(rule, "null")).isFalse();
        assertThat(granted(rule, ALLOWED, ALLOWED)).isFalse();
    }

    // TODO-CASE An empty list allows only requests without an Origin.
    @Test
    void anEmptyListAllowsOnlyRequestsWithoutAnOrigin() {
        AllowedOrigins rule = new AllowedOrigins(List.of());

        assertThat(granted(rule)).isTrue();
        assertThat(granted(rule, ALLOWED)).isFalse();
    }
}
