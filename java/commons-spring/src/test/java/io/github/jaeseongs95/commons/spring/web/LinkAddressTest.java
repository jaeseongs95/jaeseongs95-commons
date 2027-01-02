// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerKind;

/** An address of another program is http or https with a host, without user information, backslash or control character. */
@VeridgerKind("UNIT")
class LinkAddressTest {

    // TODO-CASE an http or https address with a host is usable, whatever the case of the scheme and with blanks around it
    @ParameterizedTest
    @ValueSource(strings = {"http://example.test/a", "HTTPS://EXAMPLE.TEST/b", "  https://example.test/c  ", "http://127.0.0.1:8080", "https://[::1]:8443/x"})
    void aUsableAddress(String address) {
        assertTrue(LinkAddress.isUsable(address));
    }

    // TODO-CASE another scheme, a missing host, user information, a backslash, a control character and a broken address are not usable
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "ftp://example.test/c", "javascript:alert(1)", "https:///a", "https://", "https://:443", "https:/example.test/a",
        "https://user:pw@example.test/a", "https://example.test\\@other.test/a", "https://example.test/\u0007bell", "https://[::1/a"})
    void anUnusableAddress(String address) {
        assertFalse(LinkAddress.isUsable(address));
        assertEquals(Optional.empty(), LinkAddress.requestTarget(address));
    }

    // TODO-CASE a request goes only to an address that keeps the URI syntax, while a link also takes what a browser escapes
    @Test
    void aRequestTargetKeepsTheSyntaxOfAUri() {
        assertEquals(Optional.of(URI.create("https://example.test/a%20b?x=1")), LinkAddress.requestTarget("https://example.test/a%20b?x=1"));
        for (String linkOnly : new String[] {"https://example.test/a b", "https://example.test/100%", " https://example.test/a "}) {
            assertTrue(LinkAddress.isUsable(linkOnly), linkOnly);
            assertEquals(Optional.empty(), LinkAddress.requestTarget(linkOnly), linkOnly);
        }
    }
}
