// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.reauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.Cookie;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.server.SameSiteContinuePage;
import io.github.jaeseongs95.commons.server.oauth2.CorrelatedAuthorizationRequestRepository;
import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("SEC")
class ReturnAddressesTest {
    private static final String PREFIX = "org.example.app.Reauth";
    /** Longer than a cookie holds. */
    private static final String LONG_ADDRESS = "/history?q=" + "a".repeat(20_000);

    private final ReturnAddresses addresses = new ReturnAddresses(PREFIX, null, new SecureRandom());

    // TODO-CASE A long address comes back whole to a callback without the session cookie: the cookie carries only its key.
    @Test
    void aLongAddressComesBackThroughTheSignInCookie() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String key = addresses.keep(session, LONG_ADDRESS);
        CorrelatedAuthorizationRequestRepository repository = new CorrelatedAuthorizationRequestRepository(
                new CorrelatedAuthorizationRequestRepository.Settings("APP_AUTH_REQ", "/login/oauth2/code", Duration.ofMinutes(5), true), Clock.fixed(Instant.parse("2026-12-13T10:00:00Z"), ZoneOffset.UTC),
                JsonMapper.builder().build(), new SecureRandom());
        OAuth2AuthorizationRequest request = OAuth2AuthorizationRequest.authorizationCode().authorizationUri("https://idp.example/authorize").clientId("client")
                .redirectUri("https://app.example/login/oauth2/code/mock").state("state-1").attributes(Map.of("return", key)).build();
        MockHttpServletResponse started = new MockHttpServletResponse();
        repository.saveAuthorizationRequest(request, new MockHttpServletRequest("GET", "/oauth2/authorization/mock"), started);
        String line = Objects.requireNonNull(started.getHeader(HttpHeaders.SET_COOKIE));
        assertThat(line.length()).isLessThan(4096);

        MockHttpServletRequest callback = new MockHttpServletRequest("GET", "/login/oauth2/code/mock");
        callback.setParameter("state", "state-1");
        callback.setCookies(new Cookie(repository.cookieName("state-1"), line.substring(line.indexOf('=') + 1, line.indexOf(';'))));
        OAuth2AuthorizationRequest taken = Objects.requireNonNull(repository.removeAuthorizationRequest(callback, new MockHttpServletResponse()));
        String target = addresses.take(taken.getAttribute("return")).orElseThrow();

        assertThat(callback.getSession(false)).isNull();
        assertThat(target).isEqualTo(LONG_ADDRESS);
        MockHttpServletResponse page = new MockHttpServletResponse();
        SameSiteContinuePage.write(page, Locale.ENGLISH, target, "Signed in", "Continue", "no-store");
        assertThat(page.getContentAsString()).contains("content=\"0;url=" + LONG_ADDRESS + "\"");
    }

    // TODO-CASE A key returns its address once and removes it from the session; unknown and null keys return nothing.
    @Test
    void aKeyIsUsedOnce() {
        MockHttpSession session = new MockHttpSession();
        String first = addresses.keep(session, "/one");
        String second = addresses.keep(session, "/two");

        assertThat(first).hasSize(22).isNotEqualTo(second);
        assertThat(Collections.list(session.getAttributeNames())).containsExactlyInAnyOrder(PREFIX + ".returnTo." + first, PREFIX + ".returnTo." + second);
        assertThat(addresses.take(first)).contains("/one");
        assertThat(addresses.take(first)).isEmpty();
        assertThat(addresses.take(null)).isEmpty();
        assertThat(addresses.take("unknown")).isEmpty();
        assertThat(Collections.list(session.getAttributeNames())).containsExactly(PREFIX + ".returnTo." + second);
        assertThat(addresses.take(second)).contains("/two");
    }

    // TODO-CASE An address is gone with its session.
    @Test
    void anEndedSessionForgetsItsAddresses() {
        MockHttpSession session = new MockHttpSession();
        String key = addresses.keep(session, "/one");

        session.invalidate();

        assertThat(addresses.take(key)).isEmpty();
        assertThatThrownBy(() -> addresses.keep(session, "/one")).isInstanceOf(IllegalStateException.class);
    }

    // TODO-CASE An address of elsewhere or over the limit of the caller is refused and nothing is kept; without a limit any length is kept.
    @Test
    void theLimitIsTheOneOfTheCaller() {
        MockHttpSession session = new MockHttpSession();
        ReturnAddresses limited = new ReturnAddresses(PREFIX, 10, new SecureRandom());

        assertThat(limited.take(limited.keep(session, "/" + "a".repeat(9)))).contains("/aaaaaaaaa");
        assertThatThrownBy(() -> limited.keep(session, "/" + "a".repeat(10))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> addresses.keep(session, "//evil.example/hijack")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> addresses.keep(session, "https://evil.example")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Collections.list(session.getAttributeNames())).isEmpty();
        assertThatThrownBy(() -> new ReturnAddresses(PREFIX, 0, new SecureRandom())).isInstanceOf(IllegalArgumentException.class);
    }
}
