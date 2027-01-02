// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The URI rules of an OAuth 2.1 server: server addresses are https or loopback http, and a redirect URI is matched as it was registered. */
@VeridgerKind("UNIT")
class RedirectUrisTest {
    private static final RedirectUris URIS = new RedirectUris(2000, 512);
    private static final String KELVIN = Character.toString(0x212A);

    // TODO-CASE a non-loopback http address is refused as a server address
    @ParameterizedTest
    @ValueSource(strings = {
        "http://ledger.example.test/mcp", "http://ledger.example.test:8765/mcp", "HTTP://LEDGER.EXAMPLE.COM/mcp", "http://10.0.0.5:8765/mcp",
        "http://192.168.1.10/oauth/authorize", "http://[2001:db8::1]:8765/mcp", "http://127.0.0.1.example.com/mcp", "http://localhost.example.com/mcp",
        "http://128.0.0.1/mcp", "http://127.0.0/mcp", "http://127.0.0.1.5/mcp", "http://127.256.0.1/mcp", "http://127.0.0.1000/mcp", "http://127.0.x.1/mcp",
        "http://127..0.1/mcp"})
    void nonLoopbackHttpIsRefused(String raw) {
        assertEquals(Optional.empty(), RedirectUris.canonicalHttpUri(raw));
        assertEquals(Optional.empty(), RedirectUris.originOf(raw));
    }

    // TODO-CASE https and loopback http server addresses are accepted and normalized
    @ParameterizedTest
    @CsvSource({
        "https://ledger.example.com/mcp, https://ledger.example.com/mcp",
        "HTTPS://Ledger.Example.COM:443/mcp/, https://ledger.example.com/mcp",
        "https://10.0.0.5:8443/mcp, https://10.0.0.5:8443/mcp",
        "http://127.0.0.1:8765/mcp, http://127.0.0.1:8765/mcp",
        "http://127.10.20.30:8765/mcp, http://127.10.20.30:8765/mcp",
        "http://127.255.255.255/mcp, http://127.255.255.255/mcp",
        "http://localhost:8765/mcp, http://localhost:8765/mcp",
        "HTTP://LOCALHOST:80/mcp, http://localhost/mcp",
        "http://[::1]:8765/mcp, http://[::1]:8765/mcp",
        "https://mcp.example.test/, https://mcp.example.test",
        "https://mcp.example.test//, https://mcp.example.test",
        "https://mcp.example.test/a/b///, https://mcp.example.test/a/b"})
    void httpsAndLoopbackHttpAreAccepted(String raw, String canonical) {
        assertEquals(Optional.of(canonical), RedirectUris.canonicalHttpUri(raw));
    }

    // TODO-CASE the origin of an accepted address is its scheme, host and port
    @ParameterizedTest
    @CsvSource({
        "https://ledger.example.com:8443/mcp, https://ledger.example.com:8443",
        "http://127.0.0.1:8765/mcp, http://127.0.0.1:8765",
        "http://localhost/mcp, http://localhost"})
    void theOriginIsTakenFromAnAcceptedAddress(String raw, String origin) {
        assertEquals(Optional.of(origin), RedirectUris.originOf(raw));
    }

    // TODO-CASE a server address that is blank, malformed, relative, hostless or carries user information, a query or a fragment is refused
    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "https://[::1", "mcp.example.test/mcp", "https:///mcp", "https://u@mcp.example.test/mcp",
        "https://mcp.example.test/mcp?x=1", "https://mcp.example.test/mcp#f", "ftp://mcp.example.test/mcp"})
    void malformedServerAddresses(String raw) {
        assertEquals(Optional.empty(), RedirectUris.canonicalHttpUri(raw));
        assertEquals(Optional.empty(), RedirectUris.canonicalHttpUri(null));
    }

    // TODO-CASE a redirect URI that is blank, untrimmed, malformed, with user information, a fragment or a wildcard, or neither https nor loopback http is refused
    @ParameterizedTest
    @ValueSource(strings = {"", " ", " https://client.example.test/cb", "https://client.example.test/cb ", "https://client .example.test/cb",
        "client.example.test/cb", "https://u@client.example.test/cb", "https://client.example.test/cb#f", "http://client.example.test/cb",
        "custom://client/cb", "https://oauth-redirect.googleusercontent.com/r/*", "https://client.example.test/cb?x=*"})
    void malformedRedirectUris(String raw) {
        assertEquals(Optional.empty(), URIS.validateRedirectUri(raw));
        assertFalse(URIS.redirectUriMatches(raw, "http://127.0.0.1:1/cb"));
    }

    // TODO-CASE the caller's length limit refuses a longer redirect URI, and a missing one matches nothing
    @Test
    void longAndMissingRedirectUris() {
        String longUri = "https://client.example.test/" + "a".repeat(2000);
        assertEquals(Optional.empty(), URIS.validateRedirectUri(null));
        assertEquals(Optional.empty(), URIS.validateRedirectUri(longUri));
        assertEquals(Optional.of(longUri), new RedirectUris(longUri.length(), 1).validateRedirectUri(longUri));
        assertEquals(Optional.empty(), new RedirectUris(longUri.length() - 1, 1).validateManualRedirectUri(longUri));
        assertFalse(URIS.redirectUriMatches(null, "https://client.example.test/cb"));
        assertFalse(URIS.redirectUriMatches("https://client.example.test/cb", null));
        assertTrue(URIS.redirectUriMatches("https://client.example.test/cb", "https://client.example.test/cb"));
        assertThrows(IllegalArgumentException.class, () -> new RedirectUris(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new RedirectUris(1, 0));
    }

    // TODO-CASE a control character at an edge of an address or a redirect host is refused, not trimmed away
    @ParameterizedTest
    @ValueSource(strings = {"\t", "\u000B", "\u2028", "\r\n"})
    void controlCharactersAreRefused(String control) {
        for (String raw : List.of(control, control + "https://mcp.example.test/mcp", "https://mcp.example.test/mcp" + control)) {
            assertEquals(Optional.empty(), RedirectUris.canonicalHttpUri(raw));
            assertEquals(Optional.empty(), URIS.validateRedirectUri(raw));
        }
        for (String raw : List.of(control, control + "app.example.com", "app.example.com" + control)) {
            assertEquals(Optional.empty(), RedirectUris.validateRedirectHost(raw));
        }
    }

    // TODO-CASE a registered redirect URI takes bounded trailing single-segment https wildcards and no broader one
    @Test
    void manualWildcardRedirectUris() {
        for (String accepted : List.of("https://oauth-redirect.googleusercontent.com/r/*", "https://example.com/oauth/r/*",
                "https://example.com:8443/oauth/r/*", "https://client.example.test/cb", "http://127.0.0.1:8080/cb")) {
            assertEquals(Optional.of(accepted), URIS.validateManualRedirectUri(accepted), accepted);
        }
        assertEquals(Optional.empty(), URIS.validateManualRedirectUri(null));
        assertEquals(Optional.empty(), URIS.validateManualRedirectUri("https://example.com/" + "a".repeat(2000) + "/*"));
        for (String rejected : List.of("", " ", " https://oauth-redirect.googleusercontent.com/r/*", "https://oauth-redirect.googleusercontent.com/r/* ",
                "https://example.com/*", "https://example.com/r/*/cb", "https://example.com/r/foo*", "https://*.google.com/r/cb", "https://*.google.com/r/*",
                "https://example.com/r/**", "http://127.0.0.1/r/*", "http://localhost/r/*", "http://client.example.test/r/*", "https://user@example.com/r/*",
                "https://example.com/r/?a=1/*", "https://example.com/r/#frag/*", "https://example.com//r/*", "https://example.com/r//*",
                "https://example.com/./*", "https://example.com/r/../*", "https://example.com/r/%2e%2e/*", "https://example.com/r/%2e/*",
                "https://example.com/r%2f/*", " https://example.com/r/* ", "https://example.com/bad path/*", "https:///r/*", "r/*")) {
            assertEquals(Optional.empty(), URIS.validateManualRedirectUri(rejected), rejected);
        }
    }

    // TODO-CASE a wildcard matches one safe segment on the same https host, port and prefix
    @Test
    void manualWildcardMatching() {
        String pattern = "https://oauth-redirect.googleusercontent.com/r/*";
        for (String matched : List.of("https://oauth-redirect.googleusercontent.com/r/user_bound_custom-mcp-123",
                "https://oauth-redirect.googleusercontent.com/r/a.b_c-1", "https://oauth-redirect.googleusercontent.com:443/r/abc",
                "HTTPS://OAUTH-REDIRECT.GOOGLEUSERCONTENT.COM/r/abc", "https://oauth-redirect.googleusercontent.com/r/" + "a".repeat(512))) {
            assertTrue(URIS.redirectUriMatches(pattern, matched), matched);
        }
        for (String rejected : List.of(pattern, "https://oauth-redirect.googleusercontent.com/r/", "https://oauth-redirect.googleusercontent.com/r/a/b",
                "https://oauth-redirect.googleusercontent.com/r/.", "https://oauth-redirect.googleusercontent.com/r/..",
                "https://oauth-redirect.googleusercontent.com/r/a%2fb", "https://oauth-redirect.googleusercontent.com/r/..%2fadmin",
                "https://oauth-redirect.googleusercontent.com/r/abc?x=1", "https://oauth-redirect.googleusercontent.com/r/abc#x",
                "https://user@oauth-redirect.googleusercontent.com/r/abc", "https://other.googleusercontent.com/r/abc",
                "https://oauth-redirect.googleusercontent.com:8443/r/abc", "https://oauth-redirect.googleusercontent.com/other/abc",
                "https://oauth-redirect.googleusercontent.com/r/" + "a".repeat(513))) {
            assertFalse(URIS.redirectUriMatches(pattern, rejected), rejected);
        }
        assertTrue(URIS.redirectUriMatches("https://client.example.test/r/*", "https://client.example.test/r/abc"));
        assertFalse(URIS.redirectUriMatches("https://client.example.test/r/*", "http://client.example.test/r/abc"));
        assertTrue(URIS.redirectUriMatches("https://example.com:8443/r/*", "https://example.com:8443/r/id1"));
        assertFalse(URIS.redirectUriMatches("https://example.com:8443/r/*", "https://example.com/r/id1"));
        assertFalse(URIS.redirectUriMatches("https://example.com/*", "https://example.com/*"));
    }

    // TODO-CASE a loopback IP literal redirect matches its registration on any port
    @ParameterizedTest
    @CsvSource({
        "http://127.0.0.1:43210/oauth/callback, http://127.0.0.1:50001/oauth/callback",
        "http://127.0.0.1/oauth/callback, http://127.0.0.1:50001/oauth/callback",
        "http://127.0.0.1:43210/oauth/callback, http://127.0.0.1/oauth/callback",
        "http://[::1]:43210/cb?app=1, http://[::1]:61000/cb?app=1",
        "HTTP://127.0.0.1:43210/cb, http://127.0.0.1:50001/cb",
        "http://localhost:43210/cb, http://localhost:43210/cb"})
    void aLoopbackRedirectMatchesOnAnyPort(String registered, String requested) {
        assertTrue(URIS.redirectUriMatches(registered, requested));
    }

    // TODO-CASE any other difference from a registered redirect URI does not match
    @ParameterizedTest
    @CsvSource({
        "http://127.0.0.1:43210/oauth/callback, http://127.0.0.1:50001/oauth/other",
        "http://127.0.0.1:43210/oauth/callback, http://127.0.0.1:50001/oauth/callback/",
        "http://127.0.0.1:43210/cb?app=1, http://127.0.0.1:50001/cb?app=2",
        "http://127.0.0.1:43210/cb?app=1, http://127.0.0.1:50001/cb",
        "http://127.0.0.1:43210/cb, http://[::1]:43210/cb",
        "http://127.0.0.1:43210/cb, http://127.0.0.2:43210/cb",
        "http://127.0.0.1:43210/cb, https://127.0.0.1:43210/cb",
        "http://127.0.0.1:43210/cb, http://127.0.0.1:50001/cb#frag",
        "http://127.0.0.1:43210/cb, http://user@127.0.0.1:50001/cb",
        "http://localhost:43210/cb, http://localhost:50001/cb",
        "http://localhost:43210/cb, http://127.0.0.1:43210/cb",
        "https://client.example.test:8443/cb, https://client.example.test:9443/cb",
        "https://client.example.test/cb, https://client.example.test:443/cb"})
    void anyOtherDifferenceDoesNotMatch(String registered, String requested) {
        assertFalse(URIS.redirectUriMatches(registered, requested));
    }

    // TODO-CASE a self-registered client has loopback redirects and the exact allowed https hosts only
    @Test
    void dynamicallyRegisteredRedirects() {
        assertTrue(URIS.isLoopbackRedirectUri("http://localhost:1/cb"));
        assertTrue(URIS.isLoopbackRedirectUri("https://[::1]/cb"));
        assertFalse(URIS.isLoopbackRedirectUri("https://client.example.test/cb"));
        assertFalse(URIS.isLoopbackRedirectUri(null));
        assertTrue(URIS.isAllowedDcrRedirectUri("http://127.0.0.1:5/cb", List.of()));
        assertTrue(URIS.isAllowedDcrRedirectUri("https://App.Example.com/cb", List.of("app.example.com")));
        assertFalse(URIS.isAllowedDcrRedirectUri("https://sub.app.example.com/cb", List.of("app.example.com")));
        assertFalse(URIS.isAllowedDcrRedirectUri("https://app.example.com/cb", List.of()));
        assertFalse(URIS.isAllowedDcrRedirectUri("http://app.example.com/cb", List.of("app.example.com")));
    }

    // TODO-CASE a redirect host is an exact host name, and the host of a redirect URI is shown in lower case
    @Test
    void redirectHosts() {
        assertEquals(Optional.of("app.example.com"), RedirectUris.validateRedirectHost(" App.Example.COM "));
        assertEquals(Optional.of("a".repeat(63)), RedirectUris.validateRedirectHost("a".repeat(63)));
        for (String refused : List.of("", "a".repeat(64), ("a".repeat(63) + ".").repeat(4) + "a", "-a.com", "a-.com", "a..com", "a.com:443",
                "https://a.com", "a.com/x", "*.a.com", "a b.com")) {
            assertEquals(Optional.empty(), RedirectUris.validateRedirectHost(refused), refused);
        }
        assertEquals(Optional.empty(), RedirectUris.validateRedirectHost(null));
        // the Kelvin sign is no letter of a host name, although its lower case is k
        assertEquals(Optional.empty(), RedirectUris.validateRedirectHost(KELVIN + "example.test"));
        assertEquals("app.example.com", RedirectUris.extractRedirectHost("https://App.Example.com:8443/cb"));
        assertEquals("", RedirectUris.extractRedirectHost("https://[::1"));
        assertEquals("", RedirectUris.extractRedirectHost("urn:x"));
        assertEquals("", RedirectUris.extractRedirectHost(null));
    }
}
