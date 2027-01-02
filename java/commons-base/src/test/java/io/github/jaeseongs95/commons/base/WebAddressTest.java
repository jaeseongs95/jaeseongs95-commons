// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule for every address a program of the client side connects to or opens: {@code https}, or {@code http} for a loopback host only. */
@VeridgerKind("UNIT")
class WebAddressTest {
    private static final String KELVIN = Character.toString(0x212A);

    /** Long past what a linear judgement takes on any machine: it only ends a run that is stuck. */
    private static final Duration STUCK = Duration.ofMinutes(2);

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0153")
    @ValueSource(strings = {"https://example.test", "HTTPS://Example.Test/mcp", "https://10.0.0.5:8443/x?y=1", "https://[2001:db8::1]",
            "https://127.0.0.1", "http://localhost", "http://LOCALHOST:8080/mcp", "http://127.0.0.1:8765", "http://127.1.2.3",
            "http://[::1]:9", "http://[0:0:0:0:0:0:0:1]", "http://[::ffff:127.0.0.1]", "HTTP://127.0.0.1"})
    void allowed(String address) {
        assertTrue(WebAddress.isAllowed(URI.create(address)), address);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0154")
    @ValueSource(strings = {"http://example.test", "http://example.test:80/mcp", "http://10.0.0.5", "http://192.168.1.2:8765",
            "http://0.0.0.0", "http://[2001:db8::1]", "http://[::ffff:10.0.0.5]", "http://localhost.example.test",
            "http://127.0.0.1.example.test", "https://256.1.1.1", "ftp://127.0.0.1", "file:///C:/Windows/System32/calc.exe",
            "smb://server/share", "javascript:alert(1)", "mailto:someone@example.test", "https:///no-host", "http:/no-host",
            "/relative/path", "//example.test/path"})
    void notAllowed(String address) {
        assertFalse(WebAddress.isAllowed(URI.create(address)), address);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0155")
    void remoteRequiresANonLoopbackHost() {
        assertTrue(WebAddress.isRemote(URI.create("https://example.test/mcp")));
        assertTrue(WebAddress.isRemote(URI.create("https://10.0.0.5:8443/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("http://127.0.0.1:8080/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("https://localhost/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("http://[::1]:8080/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("https:///no-host")));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0156")
    @ValueSource(strings = {"127.0.0.1", "0.0.0.0", "255.255.255.255", "1.2.3.4", "::1", "0:0:0:0:0:0:0:1", "2001:db8::1", "::",
            "::ffff:127.0.0.1", "1:2:3:4:5:6:1.2.3.4", "FE80::ABCD"})
    void anAddressOfFourNumbersOrOfIpv6IsALiteral(String name) {
        assertTrue(WebAddress.isLiteral(name));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0157")
    @ValueSource(strings = {"", ".", "...", "....", "1.2.3", "1.2.3.4.5", "1..2.3", ".1.2.3", "1.2.3.", "1234.1.1.1", "a.b.c.d",
            "localhost", "example.test", "127.0.0.1.example.test", "12345", "abcdef", "::g", "::1%eth0", "::1 ", "[::1]",
            "256.1.1.1", "999.0.0.1", "1.1.1.256", ":", ":::", "a:", ":.", "1.2.3.4:", "1.:", ":1.2.3.4.5.6", "1:2:3:4:5:6:7:8:9",
            "١.٢.٣.٤"})
    void anythingElseIsNotALiteral(String name) {
        assertFalse(WebAddress.isLiteral(name));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0158")
    void aLongColonOrDotTextIsJudgedInLinearTime() {
        // Long enough that a judgement that grows with the square of the length would take hours, so the bound only ends a
        // stuck run: a linear one is done in moments on any machine.
        int length = 5_000_000;
        String colons = ":".repeat(length);
        assertTimeoutPreemptively(STUCK, () -> {
            assertFalse(WebAddress.isLiteral(colons));
            assertFalse(WebAddress.isLiteral(colons + "x"));
            assertFalse(WebAddress.isLiteral("a".repeat(length) + "g"));
            assertFalse(WebAddress.isLiteral(".".repeat(length)));
            assertFalse(WebAddress.isLiteral("1.".repeat(length / 2)));
        });
    }

    // TODO-CASE the origin of an allowed address is its scheme in lower case and its authority
    @Test
    void theOriginIsSchemeAndAuthority() {
        assertEquals(Optional.of(URI.create("https://ledger.example.org:8443")), WebAddress.origin(URI.create("https://ledger.example.org:8443/")));
        assertEquals(Optional.of(URI.create("https://mcp.example.org")), WebAddress.origin(URI.create("HTTPS://mcp.example.org")));
        assertEquals(Optional.of(URI.create("https://example.test")), WebAddress.origin(URI.create("https://example.test/mcp")));
        assertEquals(Optional.of(URI.create("http://[::1]:8765")), WebAddress.origin(URI.create("http://[::1]:8765")));
        assertEquals(Optional.of(URI.create("http://LOCALHOST")), WebAddress.origin(URI.create("HTTP://LOCALHOST")));
    }

    // TODO-CASE an address that is not allowed or carries user information, a query or a fragment has no origin
    @ParameterizedTest
    @ValueSource(strings = {"http://example.test", "http://10.0.0.5:8765", "ftp://example.test", "mcp.example.org", "https:///nohost",
            "https://user:secret@example.test", "https://example.test?a=b", "https://example.test#fragment", "mailto:a@example.test"})
    void noOrigin(String address) {
        assertEquals(Optional.empty(), WebAddress.origin(URI.create(address)), address);
    }

    // TODO-CASE a path beyond the root is told from none
    @Test
    void aPathBeyondTheRootIsTold() {
        assertTrue(WebAddress.hasPath(URI.create("https://example.test/mcp")));
        assertTrue(WebAddress.hasPath(URI.create("https://example.test//")));
        assertFalse(WebAddress.hasPath(URI.create("https://example.test")));
        assertFalse(WebAddress.hasPath(URI.create("https://example.test/")));
        assertFalse(WebAddress.hasPath(URI.create("mailto:a@example.test")));
    }

    // TODO-CASE a host name has labels of letters, digits and inner hyphens within the lengths of RFC 1123
    @Test
    void hostNames() {
        String longest = ("a".repeat(63) + ".").repeat(3) + "a".repeat(61);
        for (String name : List.of("localhost", "App.Example.COM", "a-1.example", "1.2.3.4", "a".repeat(63), longest)) {
            assertTrue(WebAddress.isHostName(name), name);
        }
        for (String name : List.of("", ".", "a.", ".a", "a..b", "-a.com", "a-.com", "a_b.com", "a b", "a.com:443", "[::1]", KELVIN + "example.test",
                "한글.example", "a".repeat(64), longest + "a")) {
            assertFalse(WebAddress.isHostName(name), name);
        }
    }

    // TODO-CASE only characters outside ASCII are percent-encoded, without Unicode normalization
    @Test
    void charactersOutsideAsciiArePercentEncoded() {
        assertEquals("/history?q=%ED%95%9C%EA%B8%80+%C3%A9 %C3%A9", WebAddress.asciiEncoded("/history?q=한글+%C3%A9 é"));
        assertEquals("/e%CC%81", WebAddress.asciiEncoded("/e\u0301"));
        assertEquals("/%F0%9F%98%80", WebAddress.asciiEncoded("/\uD83D\uDE00"));
        assertEquals("/%ED%A0%80", WebAddress.asciiEncoded("/\uD800"));
        assertEquals("/a b\r\n%zz", WebAddress.asciiEncoded("/a b\r\n%zz"));
    }
}
