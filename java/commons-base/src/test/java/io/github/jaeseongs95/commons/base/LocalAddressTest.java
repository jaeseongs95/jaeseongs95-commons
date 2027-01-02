// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** An address that a request sent is followed only when it leads to a page of the application. */
@VeridgerKind("UNIT")
class LocalAddressTest {
    // TODO-CASE a path of this server within the length is local and every other address is not
    @Test
    void onlyAPathOfThisServer() {
        assertTrue(LocalAddress.isLocal("/", 1));
        assertTrue(LocalAddress.isLocal("/rules?tab=global&q=한글", 512));
        assertTrue(LocalAddress.isLocal("/" + "a".repeat(511), 512));
        for (String refused : List.of("", "rules", "https://evil.example", "//evil.example", "/rules\\evil", "/rules#frag", "/rules\u0007bell",
                "/rules\u007Fdel", "/rules\u0085c1", "/\t/evil", "/ok\r\nSet-Cookie: x=1", "/" + "a".repeat(512))) {
            assertFalse(LocalAddress.isLocal(refused, 512), refused);
        }
        assertThrows(IllegalArgumentException.class, () -> LocalAddress.isLocal("/", 0));
    }

    // TODO-CASE an address to go back to is the local one without white space at its ends, otherwise the fallback
    @Test
    void theAddressOrTheFallback() {
        assertEquals("/rules?tab=global", LocalAddress.safe(" /rules?tab=global ", "/home", 512));
        for (String refused : List.of("", "   ", "https://evil.example", "//evil.example", "/rules\\evil", "/rules#frag", "/rules\u0085c1",
                "/" + "a".repeat(512), " /" + "a".repeat(511))) {
            assertEquals("/home", LocalAddress.safe(refused, "/home", 512), refused);
        }
        assertEquals("/home", LocalAddress.safe(null, "/home", 512));
        assertThrows(IllegalArgumentException.class, () -> LocalAddress.safe(null, "/home", 0));
    }
}
