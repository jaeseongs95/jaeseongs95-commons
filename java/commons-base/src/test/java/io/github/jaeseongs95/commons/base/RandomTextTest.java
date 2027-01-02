// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.SecureRandom;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Random texts have the length and letters their bytes give, and a call that could not give one is refused. */
@VeridgerKind("UNIT")
class RandomTextTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0133")
    void randomTextsMatchExpectedCharsetAndRejectInvalidArguments() {
        SecureRandom random = new SecureRandom();
        String hex = RandomText.hex(random, 16);
        String b64 = RandomText.base64Url(random, 16);
        assertTrue(hex.matches("^[0-9a-f]{32}$"), hex);
        assertTrue(b64.matches("^[A-Za-z0-9_-]{22}$"), b64);

        assertThrows(IllegalArgumentException.class, () -> RandomText.hex(random, 0));
        assertThrows(IllegalArgumentException.class, () -> RandomText.hex(random, -4));
        assertThrows(IllegalArgumentException.class, () -> RandomText.hex(nullValue(), 16));
        assertThrows(IllegalArgumentException.class, () -> RandomText.base64Url(random, 0));
        assertThrows(IllegalArgumentException.class, () -> RandomText.base64Url(random, -1));
        assertThrows(IllegalArgumentException.class, () -> RandomText.base64Url(nullValue(), 16));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }
}
