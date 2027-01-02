// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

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

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    // TODO-CASE a secret text is exactly the asked bytes of the given source, in characters that can be wiped
    @Test
    void theCharactersComeFromTheGivenSource() {
        int[] requested = new int[1];
        SecureRandom fixed = new SecureRandom() {
            @Serial
            private static final long serialVersionUID = 1L;

            @Override
            public void nextBytes(byte[] bytes) {
                requested[0] += bytes.length;
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) i;
                }
            }
        };
        byte[] expected = new byte[32];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) i;
        }

        char[] token = RandomText.base64UrlChars(fixed, 32);

        assertEquals(32, requested[0]);
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(expected), String.valueOf(token));
        assertThrows(IllegalArgumentException.class, () -> RandomText.base64UrlChars(fixed, 0));
        assertThrows(IllegalArgumentException.class, () -> RandomText.base64UrlChars(nullValue(), 16));
    }

    // TODO-CASE a code picks each character from the alphabet and stands in groups
    @Test
    void aCodeStandsInGroups() {
        SecureRandom counting = new SecureRandom() {
            @Serial
            private static final long serialVersionUID = 1L;

            private int next;

            @Override
            public int nextInt(int bound) {
                return next++ % bound;
            }
        };

        assertEquals("ABCD-EFGA-BC", RandomText.code(counting, "ABCDEFG", 10, 4, '-'));
        String code = RandomText.code(new SecureRandom(), "ABCDEFGHJKLMNPQRSTUVWXYZ23456789", 20, 4, '-');
        assertTrue(code.matches("([A-HJ-NP-Z2-9]{4}-){4}[A-HJ-NP-Z2-9]{4}"), code);
        assertEquals("xxx", RandomText.code(new SecureRandom(), "x", 3, 9, '-'));
        assertThrows(IllegalArgumentException.class, () -> RandomText.code(counting, "", 4, 4, '-'));
        assertThrows(IllegalArgumentException.class, () -> RandomText.code(counting, "a\uD83D\uDE00", 4, 4, '-'));
        assertThrows(IllegalArgumentException.class, () -> RandomText.code(counting, "ab", 0, 4, '-'));
        assertThrows(IllegalArgumentException.class, () -> RandomText.code(counting, "ab", 4, 0, '-'));
    }
}
