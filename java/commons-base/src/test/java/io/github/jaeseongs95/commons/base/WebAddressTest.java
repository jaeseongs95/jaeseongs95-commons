// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The rule for every address a program of the client side connects to or opens: {@code https}, or {@code http} for a loopback host only. */
@VeridgerKind("UNIT")
class WebAddressTest {
    /** Long past what a linear judgement takes on any machine: it only ends a run that is stuck. */
    private static final Duration STUCK = Duration.ofMinutes(2);

    // TODO-CASE Https of any host and http of a loopback host are allowed; every other address is not.
    @ParameterizedTest
    @ValueSource(strings = {"https://example.test", "HTTPS://Example.Test/mcp", "https://10.0.0.5:8443/x?y=1", "https://[2001:db8::1]",
            "https://127.0.0.1", "http://localhost", "http://LOCALHOST:8080/mcp", "http://127.0.0.1:8765", "http://127.1.2.3",
            "http://[::1]:9", "http://[0:0:0:0:0:0:0:1]", "http://[::ffff:127.0.0.1]", "HTTP://127.0.0.1"})
    void allowed(String address) {
        assertTrue(WebAddress.isAllowed(URI.create(address)), address);
    }

    // TODO-CASE Http of another host, another scheme, an opaque address, no host and no scheme are not allowed.
    @ParameterizedTest
    @ValueSource(strings = {"http://example.test", "http://example.test:80/mcp", "http://10.0.0.5", "http://192.168.1.2:8765",
            "http://0.0.0.0", "http://[2001:db8::1]", "http://[::ffff:10.0.0.5]", "http://localhost.example.test",
            "http://127.0.0.1.example.test", "https://256.1.1.1", "ftp://127.0.0.1", "file:///C:/Windows/System32/calc.exe",
            "smb://server/share", "javascript:alert(1)", "mailto:someone@example.test", "https:///no-host", "http:/no-host",
            "/relative/path", "//example.test/path"})
    void notAllowed(String address) {
        assertFalse(WebAddress.isAllowed(URI.create(address)), address);
    }

    // TODO-CASE Only an address with a host that is not a loopback host is remote.
    @Test
    void remoteRequiresANonLoopbackHost() {
        assertTrue(WebAddress.isRemote(URI.create("https://example.test/mcp")));
        assertTrue(WebAddress.isRemote(URI.create("https://10.0.0.5:8443/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("http://127.0.0.1:8080/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("https://localhost/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("http://[::1]:8080/mcp")));
        assertFalse(WebAddress.isRemote(URI.create("https:///no-host")));
    }

    // TODO-CASE An address of four numbers or of IPv6 is a literal.
    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1", "0.0.0.0", "255.255.255.255", "1.2.3.4", "::1", "0:0:0:0:0:0:0:1", "2001:db8::1", "::",
            "::ffff:127.0.0.1", "1:2:3:4:5:6:1.2.3.4", "FE80::ABCD"})
    void anAddressOfFourNumbersOrOfIpv6IsALiteral(String name) {
        assertTrue(WebAddress.isLiteral(name));
    }

    // TODO-CASE Any other text is not a literal address.
    @ParameterizedTest
    @ValueSource(strings = {"", ".", "...", "....", "1.2.3", "1.2.3.4.5", "1..2.3", ".1.2.3", "1.2.3.", "1234.1.1.1", "a.b.c.d",
            "localhost", "example.test", "127.0.0.1.example.test", "12345", "abcdef", "::g", "::1%eth0", "::1 ", "[::1]",
            "256.1.1.1", "999.0.0.1", "1.1.1.256", ":", ":::", "a:", ":.", "1.2.3.4:", "1.:", ":1.2.3.4.5.6", "1:2:3:4:5:6:7:8:9",
            "١.٢.٣.٤"})
    void anythingElseIsNotALiteral(String name) {
        assertFalse(WebAddress.isLiteral(name));
    }

    // TODO-CASE A long text of colons or dots is judged in linear time.
    @Test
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
}
