// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class LoopbackSecretFilterTest {

    private final LoopbackSecretFilter filter = new LoopbackSecretFilter("client", "s3cret", "program", request -> "/back".equals(request.getRequestURI()));

    private static String basic(String text) {
        return "Basic " + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private MockHttpServletResponse answer(MockHttpServletRequest request, MockFilterChain chain) throws ServletException, IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    // TODO-CASE A request with the user and the secret passes.
    @Test
    void theSecretPasses() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/call");
        request.addHeader("Authorization", basic("client:s3cret"));
        MockFilterChain chain = new MockFilterChain();

        assertThat(answer(request, chain).getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    // TODO-CASE A request without the secret, with another user or another secret gets 401 with the challenge and goes no further.
    @Test
    void withoutTheSecretNothingPasses() throws Exception {
        for (String authorization : new String[] {null, basic("client:wrong"), basic("other:s3cret"), "Bearer s3cret", basic("client:s3cret") + "x"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/call");
            if (authorization != null) {
                request.addHeader("Authorization", authorization);
            }
            MockFilterChain chain = new MockFilterChain();

            MockHttpServletResponse response = answer(request, chain);

            assertThat(response.getStatus()).as("%s", authorization).isEqualTo(401);
            assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Basic realm=\"program\"");
            assertThat(chain.getRequest()).isNull();
        }
    }

    // TODO-CASE A request that a page of a browser sent gets 403 even with the secret.
    @Test
    void aRequestOfAPageIsRefused() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/call");
        request.addHeader("Authorization", basic("client:s3cret"));
        request.addHeader("Origin", "http://127.0.0.1:1");
        MockFilterChain chain = new MockFilterChain();

        assertThat(answer(request, chain).getStatus()).isEqualTo(403);
        assertThat(chain.getRequest()).isNull();
    }

    // TODO-CASE An exempted request passes without a secret and with an origin.
    @Test
    void anExemptedRequestPasses() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/back");
        request.addHeader("Origin", "null");
        MockFilterChain chain = new MockFilterChain();

        assertThat(answer(request, chain).getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isSameAs(request);
    }

    // TODO-CASE A user with a colon, an empty secret and a realm that would break the challenge are refused.
    @Test
    void anUnusableSetupIsRefused() {
        assertThatThrownBy(() -> new LoopbackSecretFilter("a:b", "s", "r", _ -> false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoopbackSecretFilter("a", "", "r", _ -> false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoopbackSecretFilter("a", "s", "r\"", _ -> false)).isInstanceOf(IllegalArgumentException.class);
    }
}
