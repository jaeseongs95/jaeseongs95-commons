// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.resource.BearerTokenError;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class PlainBearerEntryPointTest {
    private static MockHttpServletResponse challenge(AuthenticationException failure) {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new PlainBearerEntryPoint().commence(new MockHttpServletRequest("POST", "/mcp"), response, failure);
        return response;
    }

    // TODO-CASE A failure without an OAuth error is a bare Bearer challenge with status 401 and no metadata parameter.
    @Test
    void aMissingTokenIsABareChallenge() {
        MockHttpServletResponse response = challenge(new BadCredentialsException("missing"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeaders(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer");
    }

    // TODO-CASE The challenge names error, description, URI and scope and takes the status of a bearer token error.
    @Test
    void theChallengeKeepsTheErrorOfTheFailure() {
        MockHttpServletResponse response = challenge(new OAuth2AuthenticationException(
                new BearerTokenError("invalid_request", HttpStatus.BAD_REQUEST, "Bearer token is malformed", "https://errors.example/b", "mcp:tools")));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getHeaders(HttpHeaders.WWW_AUTHENTICATE)).containsExactly("Bearer error=\"invalid_request\", "
                + "error_description=\"Bearer token is malformed\", error_uri=\"https://errors.example/b\", scope=\"mcp:tools\"");
    }

    // TODO-CASE A value with a quote, a backslash, a control character or non-ASCII text is left out, so the header cannot be forged.
    @Test
    void aValueThatWouldBreakTheHeaderIsLeftOut() {
        for (String description : new String[] {"say \"no\"", "a\\b", "line\r\nbreak", "caf\u00e9"}) {
            MockHttpServletResponse response = challenge(new OAuth2AuthenticationException(new OAuth2Error("invalid_token", description, " ")));

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).as(description).isEqualTo("Bearer error=\"invalid_token\"");
        }
    }
}
