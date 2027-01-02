// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.csrf;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Objects;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class PageCsrfTokensTest {
    private final PageCsrfTokens tokens = new PageCsrfTokens(new HttpSessionCsrfTokenRepository());

    private MockHttpServletRequest save(String method, int status) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/page");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(status);
        tokens.saveToken(tokens.generateToken(request), request, response);
        return request;
    }

    // TODO-CASE A token makes a new session only for a page that is shown: a GET answered without an error.
    @Test
    void onlyAShownPageMakesASession() {
        assertThat(save("GET", 200).getSession(false)).isNotNull();
        assertThat(save("GET", 399).getSession(false)).isNotNull();
        assertThat(save("GET", 400).getSession(false)).isNull();
        assertThat(save("GET", 404).getSession(false)).isNull();
        assertThat(save("POST", 200).getSession(false)).isNull();
    }

    // TODO-CASE With a session every token is kept, loaded and removed as the session repository does.
    @Test
    void aSessionKeepsAndRemovesEveryToken() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/page");
        HttpSession session = request.getSession(true);
        assertThat(session).isNotNull();
        MockHttpServletResponse refused = new MockHttpServletResponse();
        refused.setStatus(403);
        CsrfToken token = tokens.generateToken(request);

        tokens.saveToken(token, request, refused);

        assertThat(Objects.requireNonNull(tokens.loadToken(request)).getToken()).isEqualTo(token.getToken());
        tokens.saveToken(null, request, refused);
        assertThat(tokens.loadToken(request)).isNull();
    }
}
