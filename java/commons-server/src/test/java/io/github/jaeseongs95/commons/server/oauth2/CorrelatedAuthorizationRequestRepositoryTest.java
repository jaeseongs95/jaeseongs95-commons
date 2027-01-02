// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.Cookie;
import java.io.Serial;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;
import tools.jackson.databind.json.JsonMapper;

@VeridgerKind("UNIT")
class CorrelatedAuthorizationRequestRepositoryTest {
    private static final String COOKIE_NAME = "APP_OAUTH2_AUTH_REQ";
    private static final String CALLBACK_PATH = "/login/oauth2/code";
    private static final Duration TTL = Duration.ofMinutes(5);

    private static CorrelatedAuthorizationRequestRepository repository(Clock clock, boolean secure) {
        return new CorrelatedAuthorizationRequestRepository(new CorrelatedAuthorizationRequestRepository.Settings(COOKIE_NAME, CALLBACK_PATH, TTL, secure), clock,
                JsonMapper.builder().build(), new SecureRandom());
    }

    private static final Instant START = Instant.parse("2026-12-16T12:00:00Z");
    /** The name of the OpenID Connect {@code nonce} parameter and attribute (OIDC Core, section 3.1.2.1). */
    private static final String NONCE = "nonce";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    /** The size of the request headers Tomcat accepts by default ({@code server.max-http-request-header-size}). */
    private static final int DEFAULT_HEADER_BYTES = 8 * 1024;

    @Test
    @VeridgerCase("CF-TC-UNIT-0159")
    void concurrentLoginTabsEachHaveTheirOwnCookie() {
        CorrelatedAuthorizationRequestRepository repo = repository(Clock.fixed(START, ZoneOffset.UTC), true);
        OAuth2AuthorizationRequest tab1 = request("state-tab-1");
        OAuth2AuthorizationRequest tab2 = request("state-tab-2");

        // the browser sends no correlation cookie to the start: its path is the one of the callback
        MockHttpServletResponse started1 = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(tab1, new MockHttpServletRequest("GET", "/oauth2/authorization/mock"), started1);
        MockHttpServletResponse started2 = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(tab2, new MockHttpServletRequest("GET", "/oauth2/authorization/mock"), started2);

        String line1 = setCookie(started1);
        assertThat(line1).startsWith("__Secure-" + COOKIE_NAME + "_")
                .startsWith(repo.cookieName("state-tab-1") + "=")
                .contains("HttpOnly", "Secure", "SameSite=Lax", "Path=" + CALLBACK_PATH, "Max-Age=300");
        Cookie cookie1 = cookieOf(line1);
        Cookie cookie2 = cookieOf(setCookie(started2));
        assertThat(cookie2.getName()).isEqualTo(repo.cookieName("state-tab-2"))
                .isNotEqualTo(cookie1.getName());
        assertThat(cookie2.getValue()).isNotEqualTo(cookie1.getValue());

        // the callback of tab 1 comes back with the cookies of both tabs and without the session cookie
        MockHttpServletRequest back1 = callback("state-tab-1", cookie1, cookie2);
        MockHttpServletResponse cleared1 = new MockHttpServletResponse();
        assertSameRequest(repo.loadAuthorizationRequest(back1), tab1);
        OAuth2AuthorizationRequest taken = repo.removeAuthorizationRequest(back1, cleared1);
        assertSameRequest(taken, tab1);
        assertThat(CorrelatedAuthorizationRequestRepository.taken(back1)).isSameAs(taken);
        // the callback deletes its cookie: the browser does not bring it again
        assertThat(cleared1.getHeaders(HttpHeaders.SET_COOKIE)).singleElement().satisfies(line -> assertThat(line)
                .startsWith(cookie1.getName() + "=;").contains("Max-Age=0", "Path=/login/oauth2/code", "Secure"));

        MockHttpServletRequest back2 = callback("state-tab-2", cookie1, cookie2);
        assertSameRequest(repo.removeAuthorizationRequest(back2, new MockHttpServletResponse()), tab2);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0160")
    void aFullRequestComesBackEqual() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        OAuth2AuthorizationRequest full = fullRequest();

        OAuth2AuthorizationRequest back = Objects.requireNonNull(
                repo.loadAuthorizationRequest(callback("state-full", begin(repo, full))));

        assertSameRequest(back, full);
        assertThat(back.getAdditionalParameters()).isEmpty();
        assertThat(back.getAuthorizationRequestUri()).startsWith(full.getAuthorizationUri() + "?")
                .doesNotContain(PkceParameterNames.CODE_CHALLENGE);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0161")
    void aCookieOpensOnlyItsOwnSignIn() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie cookie1 = begin(repo, "state-tab-1");
        Cookie cookie2 = begin(repo, "state-tab-2");

        assertThat(repo.loadAuthorizationRequest(callback("state-tab-2", cookie1))).isNull();
        assertThat(repo.loadAuthorizationRequest(callback("state-tab-2",
                new Cookie(cookie2.getName(), cookie1.getValue())))).isNull();
        assertThat(repo.loadAuthorizationRequest(callback("state-tab-2", cookie2))).isNotNull();
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0162")
    @ValueSource(strings = {"", "   ", "too-short", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA+"})
    void aCookieOfAnotherFormFindsNothing(String forged) {
        CorrelatedAuthorizationRequestRepository repo = repository();
        begin(repo, "state-forged");

        Cookie cookie = new Cookie(repo.cookieName("state-forged"), forged);
        assertThat(repo.loadAuthorizationRequest(callback("state-forged", cookie))).isNull();
        assertThat(repo.removeAuthorizationRequest(callback("state-forged", cookie), new MockHttpServletResponse()))
                .isNull();
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0163")
    // the version, the ends of the nonce of 16 bytes, the first byte of the ciphertext and the last of the tag
    @ValueSource(ints = {0, 1, 16, 17, -1})
    void aChangedByteOpensNothing(int position) {
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie made = begin(repo, "state-changed");
        byte[] bytes = DECODER.decode(made.getValue());
        int at = position < 0 ? bytes.length + position : position;
        bytes[at] ^= 0x01;

        Cookie changed = new Cookie(made.getName(), ENCODER.encodeToString(bytes));
        assertThat(repo.loadAuthorizationRequest(callback("state-changed", changed))).isNull();
        assertThat(repo.loadAuthorizationRequest(callback("state-changed", made))).isNotNull();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0164")
    void anotherKeyOrVersionOpensNothing() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie fromOther = begin(repository(), "state-key");
        assertThat(repo.loadAuthorizationRequest(callback("state-key", fromOther))).isNull();

        Cookie made = begin(repo, "state-version");
        byte[] bytes = DECODER.decode(made.getValue());
        assertThat(bytes[0]).isEqualTo(CorrelatedAuthorizationRequestRepository.VERSION);
        bytes[0] = 2;
        assertThat(repo.loadAuthorizationRequest(callback("state-version",
                new Cookie(made.getName(), ENCODER.encodeToString(bytes))))).isNull();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0165")
    void onlyTheCanonicalTextOpens() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie made = null;
        String state = null;
        // a value whose length leaves spare bits in its last character: the length follows the length of the state, so one
        // of a few states gives one
        for (int i = 0; i < 16 && made == null; i++) {
            Cookie candidate = begin(repo, "state-canonical-" + "x".repeat(i));
            if (candidate.getValue().length() % 4 != 0) {
                made = candidate;
                state = "state-canonical-" + "x".repeat(i);
            }
        }
        assertThat(made).as("a value with spare bits").isNotNull();
        String value = made.getValue();
        String padded = value + "=".repeat(4 - value.length() % 4);
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        char last = value.charAt(value.length() - 1);
        String spare = value.substring(0, value.length() - 1) + alphabet.charAt(alphabet.indexOf(last) ^ 0x01);
        assertThat(DECODER.decode(padded)).isEqualTo(DECODER.decode(value));
        assertThat(DECODER.decode(spare)).isEqualTo(DECODER.decode(value));

        assertThat(repo.loadAuthorizationRequest(callback(state, new Cookie(made.getName(), padded)))).isNull();
        assertThat(repo.loadAuthorizationRequest(callback(state, new Cookie(made.getName(), spare)))).isNull();
        assertThat(repo.loadAuthorizationRequest(callback(state, made))).isNotNull();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0166")
    void aValueTheBrowserSendsIsNeverTakenOver() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie chosen = new Cookie(repo.cookieName("state-chosen"), "c".repeat(43));
        MockHttpServletRequest start = new MockHttpServletRequest("GET", "/oauth2/authorization/mock");
        start.setCookies(chosen);
        MockHttpServletResponse started = new MockHttpServletResponse();

        repo.saveAuthorizationRequest(request("state-chosen"), start, started);

        Cookie made = cookieOf(setCookie(started));
        assertThat(made.getValue()).isNotEqualTo(chosen.getValue()).matches("[A-Za-z0-9_-]+");
        assertThat(repo.loadAuthorizationRequest(callback("state-chosen", chosen))).isNull();
        assertThat(repo.loadAuthorizationRequest(callback("state-chosen", made))).isNotNull();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0167")
    void aSecondCookieOfTheNameDoesNotHideTheSignIn() {
        String state = "state-twice";
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie made = begin(repo, state);
        Cookie foreign = new Cookie(made.getName(), "c".repeat(43));

        for (MockHttpServletRequest callback : List.of(callback(state, foreign, made), callback(state, made, foreign))) {
            assertSameRequest(repo.loadAuthorizationRequest(callback), request(state));
            assertSameRequest(repo.removeAuthorizationRequest(callback, new MockHttpServletResponse()), request(state));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0168")
    void whatACookieCannotCarryIsRefused() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        OAuth2AuthorizationRequest notText = OAuth2AuthorizationRequest.from(request("state-type"))
                .attributes(attributes -> attributes.put("count", 1)).build();
        assertThatThrownBy(() -> repo.saveAuthorizationRequest(notText,
                new MockHttpServletRequest("GET", "/oauth2/authorization/mock"), new MockHttpServletResponse()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("attribute count");

        OAuth2AuthorizationRequest tooLarge = OAuth2AuthorizationRequest.from(request("state-large"))
                .attributes(attributes -> attributes.put("filler",
                        "f".repeat(CorrelatedAuthorizationRequestRepository.MAX_COOKIE_BYTES)))
                .build();
        MockHttpServletResponse refused = new MockHttpServletResponse();
        assertThatThrownBy(() -> repo.saveAuthorizationRequest(tooLarge,
                new MockHttpServletRequest("GET", "/oauth2/authorization/mock"), refused))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("does not fit");
        assertThat(refused.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0169")
    void manyStartedSignInsDoNotPushOutTheFirst() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        Cookie first = begin(repo, "state-first");
        for (int i = 0; i < 1_100; i++) {
            begin(repo, "state-other-" + i);
        }

        assertThat(repo.loadAuthorizationRequest(callback("state-first", first))).isNotNull();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0170")
    void unfinishedSignInsFitIntoTheRequestHeaders() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        List<Cookie> cookies = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            cookies.add(begin(repo, resolvedRequest()));
        }
        StringBuilder header = new StringBuilder("Cookie: ");
        for (Cookie cookie : cookies) {
            // about 900 bytes with the parameters for the provider left out, about 1,200 with them
            assertThat(cookie.getName().length() + 1 + cookie.getValue().length()).as("one cookie").isLessThan(1024);
            header.append(cookie.getName()).append('=').append(cookie.getValue()).append("; ");
        }

        // the session cookie, the request line and the other headers of a browser take the rest
        assertThat(header.length()).as("the Cookie header of six unfinished sign-ins")
                .isLessThan(DEFAULT_HEADER_BYTES * 3 / 4);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0171")
    void repositoryBoundaryPaths() {
        Instant[] now = {START};
        CorrelatedAuthorizationRequestRepository repo = repository(ticking(now), false);

        MockHttpServletRequest noState = new MockHttpServletRequest("GET", "/login/oauth2/code/mock");
        assertThat(repo.loadAuthorizationRequest(noState)).isNull();
        assertThat(repo.removeAuthorizationRequest(noState, new MockHttpServletResponse())).isNull();
        noState.setParameter("state", "   ");
        assertThat(repo.loadAuthorizationRequest(noState)).isNull();

        MockHttpServletRequest start = new MockHttpServletRequest("GET", "/app/oauth2/authorization/mock");
        start.setContextPath("/app");
        start.setSecure(true);
        MockHttpServletResponse started = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(request("state-app"), start, started);
        String line = Objects.requireNonNull(started.getHeader(HttpHeaders.SET_COOKIE));
        assertThat(line).startsWith(repo.cookieName("state-app") + "=")
                .contains("Path=/app/login/oauth2/code", "Secure");
        Cookie cookie = cookieOf(line);

        MockHttpServletRequest plain = new MockHttpServletRequest("GET", "/oauth2/authorization/mock");
        MockHttpServletResponse plainStarted = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(request("state-plain"), plain, plainStarted);
        assertThat(plainStarted.getHeader(HttpHeaders.SET_COOKIE)).doesNotContain("Secure");

        now[0] = now[0].plus(TTL);
        MockHttpServletRequest expired = callback("state-app", cookie);
        expired.setContextPath("/app");
        assertThat(repo.loadAuthorizationRequest(expired)).isNull();
        assertThat(repo.removeAuthorizationRequest(expired, new MockHttpServletResponse())).isNull();
        assertThat(CorrelatedAuthorizationRequestRepository.taken(expired)).isNull();

        now[0] = START;
        Cookie live = begin(repo, "state-live");
        MockHttpServletRequest removing = callback("state-live", live);
        MockHttpServletResponse removed = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(null, removing, removed);
        assertThat(removed.getHeader(HttpHeaders.SET_COOKIE)).startsWith(live.getName() + "=;").contains("Max-Age=0");
        now[0] = START.plus(TTL).minusMillis(1);
        assertThat(repo.loadAuthorizationRequest(callback("state-live", live))).as("a value within its life").isNotNull();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0172")
    void noHttpSessionIsMadeOrRead() {
        CorrelatedAuthorizationRequestRepository repo = repository();

        MockHttpServletRequest anonymous = new MockHttpServletRequest("GET", "/oauth2/authorization/mock");
        repo.saveAuthorizationRequest(request("state-anonymous"), anonymous, new MockHttpServletResponse());
        assertThat(anonymous.getSession(false)).as("a session made by the start of a sign-in").isNull();

        // a browser that already has a session starts a sign-in; its callback brings the session but not the cookie
        MockHttpSession session = new MockHttpSession();
        MockHttpServletRequest start = new MockHttpServletRequest("GET", "/oauth2/authorization/mock");
        start.setSession(session);
        repo.saveAuthorizationRequest(request("state-session"), start, new MockHttpServletResponse());
        MockHttpServletRequest back = callback("state-session");
        back.setSession(session);
        assertThat(repo.loadAuthorizationRequest(back)).isNull();
        assertThat(repo.removeAuthorizationRequest(back, new MockHttpServletResponse())).isNull();
        assertThat(Collections.list(session.getAttributeNames())).as("what the sign-in put into the session").isEmpty();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0173")
    void theCookieNameNamesTheState() {
        CorrelatedAuthorizationRequestRepository secure = repository();
        CorrelatedAuthorizationRequestRepository plain = repository(Clock.fixed(START, ZoneOffset.UTC), false);
        assertThat(secure.cookieName("state-1"))
                .matches("__Secure-" + COOKIE_NAME + "_[0-9a-f]{32}")
                .isNotEqualTo(secure.cookieName("state-2"))
                .isEqualTo(secure.cookieName("state-1"))
                .isEqualTo("__Secure-" + plain.cookieName("state-1"));
        // The digest of the state, so that the name of a sign-in in progress does not change.
        assertThat(plain.cookieName("state-1")).isEqualTo(COOKIE_NAME + "_" + Digests.sha256Hex("state-1").substring(0, 32));
    }

    // TODO-CASE A correlation value too short to hold a nonce and a tag is no value and raises nothing, whatever its length.
    @Test
    void aValueTooShortToBeSealedFindsNothing() {
        CorrelatedAuthorizationRequestRepository repo = repository();
        for (int length = 1; length <= 33; length++) {
            byte[] bytes = new byte[length];
            bytes[0] = CorrelatedAuthorizationRequestRepository.VERSION;
            Cookie cookie = new Cookie(repo.cookieName("state-short"), ENCODER.encodeToString(bytes));

            assertThat(repo.loadAuthorizationRequest(callback("state-short", cookie))).as("%d bytes", length).isNull();
        }
    }

    // TODO-CASE The key and the nonce of a sealed sign-in come from the given source of randomness, and the value holds the version, that nonce and the ciphertext.
    @Test
    void theKeyAndTheNonceComeFromTheGivenRandomness() {
        CorrelatedAuthorizationRequestRepository.Settings settings = new CorrelatedAuthorizationRequestRepository.Settings(COOKIE_NAME, CALLBACK_PATH, TTL, true);
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);
        JsonMapper json = JsonMapper.builder().build();
        CorrelatedAuthorizationRequestRepository first = new CorrelatedAuthorizationRequestRepository(settings, clock, json, new Ones());
        CorrelatedAuthorizationRequestRepository second = new CorrelatedAuthorizationRequestRepository(settings, clock, json, new Ones());

        Cookie made = begin(first, "state-random");

        assertThat(begin(second, "state-random").getValue()).isEqualTo(made.getValue());
        byte[] bytes = DECODER.decode(made.getValue());
        byte[] nonce = new byte[16];
        Arrays.fill(nonce, (byte) 1);
        assertThat(Arrays.copyOfRange(bytes, 1, 17)).isEqualTo(nonce);
        assertThat(second.loadAuthorizationRequest(callback("state-random", made))).isNotNull();
    }

    /** Fills every array with ones, so a test knows the key and the nonces. */
    private static final class Ones extends SecureRandom {
        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public void nextBytes(byte[] bytes) {
            Arrays.fill(bytes, (byte) 1);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0174")
    void settingsAreChecked() {
        assertThatThrownBy(() -> new CorrelatedAuthorizationRequestRepository.Settings(" ", CALLBACK_PATH, TTL, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CorrelatedAuthorizationRequestRepository.Settings(COOKIE_NAME, "login", TTL, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CorrelatedAuthorizationRequestRepository.Settings(COOKIE_NAME, CALLBACK_PATH, Duration.ZERO, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static CorrelatedAuthorizationRequestRepository repository() {
        return repository(Clock.fixed(START, ZoneOffset.UTC), true);
    }

    /** Starts the sign-in with {@code state} and answers the cookie it set. */
    private static Cookie begin(CorrelatedAuthorizationRequestRepository repo, String state) {
        return begin(repo, request(state));
    }

    private static Cookie begin(CorrelatedAuthorizationRequestRepository repo, OAuth2AuthorizationRequest request) {
        MockHttpServletResponse started = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(request, new MockHttpServletRequest("GET", "/oauth2/authorization/mock"), started);
        return cookieOf(setCookie(started));
    }

    /** Every field of the request that the callback reads or compares. */
    private static void assertSameRequest(@Nullable OAuth2AuthorizationRequest found, OAuth2AuthorizationRequest expected) {
        assertThat(found).isNotNull();
        OAuth2AuthorizationRequest actual = Objects.requireNonNull(found);
        assertThat(actual.getGrantType()).isEqualTo(expected.getGrantType());
        assertThat(actual.getResponseType()).isEqualTo(expected.getResponseType());
        assertThat(actual.getAuthorizationUri()).isEqualTo(expected.getAuthorizationUri());
        assertThat(actual.getClientId()).isEqualTo(expected.getClientId());
        assertThat(actual.getRedirectUri()).isEqualTo(expected.getRedirectUri());
        assertThat(actual.getScopes()).containsExactlyElementsOf(expected.getScopes());
        assertThat(actual.getState()).isEqualTo(expected.getState());
        assertThat(actual.getAttributes()).containsExactlyEntriesOf(expected.getAttributes());
    }

    /** The one {@code Set-Cookie} line of {@code response}. */
    private static String setCookie(MockHttpServletResponse response) {
        List<String> lines = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(lines).hasSize(1);
        return lines.getFirst();
    }

    private static OAuth2AuthorizationRequest request(String state) {
        return OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://idp.example/authorize")
                .clientId("client-1")
                .redirectUri("https://admin.example/login/oauth2/code/mock")
                .state(state)
                .build();
    }

    /** A request as the PKCE resolver of an OpenID Connect sign-in makes it. */
    private static OAuth2AuthorizationRequest fullRequest() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put(PkceParameterNames.CODE_CHALLENGE, "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
        parameters.put(PkceParameterNames.CODE_CHALLENGE_METHOD, "S256");
        parameters.put(NONCE, "0f3d3c1fa54e1b8b8f0b3c8b8a3a2a9d8c7b6a5f4e3d2c1b0a9f8e7d6c5b4a39");
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("registration_id", "mock");
        attributes.put(PkceParameterNames.CODE_VERIFIER, "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk-very-long-verifier-x");
        attributes.put(NONCE, "n-0S6_WzA2Mj-n-0S6_WzA2Mj-n-0S6_WzA2Mj-n-0S6_WzA2Mj-n-0S6_WzA2Mj-n-0S");
        return OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://login.identity-provider.example/realms/example/protocol/openid-connect/auth")
                .clientId("admin-console")
                .redirectUri("https://admin.example.com/login/oauth2/code/mock")
                .scopes(new LinkedHashSet<>(List.of("openid", "profile", "email")))
                .state("state-full")
                .additionalParameters(parameters)
                .attributes(map -> map.putAll(attributes))
                .build();
    }

    /** The request Spring Security's own resolver makes for an OpenID Connect sign-in with PKCE (random state, verifier, nonce). */
    private static OAuth2AuthorizationRequest resolvedRequest() {
        String realm = "https://login.identity-provider.example/realms/example/protocol/openid-connect/";
        ClientRegistration registration = ClientRegistration.withRegistrationId("mock")
                .clientId("admin-console")
                .clientSecret("secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email")
                .authorizationUri(realm + "auth")
                .tokenUri(realm + "token")
                .jwkSetUri(realm + "certs")
                .userNameAttributeName("sub")
                .build();
        DefaultOAuth2AuthorizationRequestResolver resolver = new DefaultOAuth2AuthorizationRequestResolver(
                new InMemoryClientRegistrationRepository(registration), "/oauth2/authorization");
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
        MockHttpServletRequest start = new MockHttpServletRequest("GET", "/oauth2/authorization/mock");
        start.setServletPath("/oauth2/authorization/mock");
        start.setScheme("https");
        start.setServerName("admin.example.com");
        start.setServerPort(443);
        return Objects.requireNonNull(resolver.resolve(start));
    }

    private static MockHttpServletRequest callback(String state, Cookie... cookies) {
        MockHttpServletRequest callback = new MockHttpServletRequest("GET", "/login/oauth2/code/mock");
        callback.setParameter("state", state);
        if (cookies.length > 0) {
            callback.setCookies(cookies);
        }
        return callback;
    }

    /** A clock that reads {@code now[0]}, which the test moves. */
    private static Clock ticking(Instant[] now) {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now[0];
            }
        };
    }

    /** The cookie of a {@code Set-Cookie} line. */
    private static Cookie cookieOf(String setCookie) {
        int eq = setCookie.indexOf('=');
        int semi = setCookie.indexOf(';', eq);
        return new Cookie(setCookie.substring(0, eq), setCookie.substring(eq + 1, semi));
    }
}
