// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

import org.jspecify.annotations.Nullable;

/** Random bytes written as text, for identifiers and tokens that nobody must guess. The caller hands in the application's one {@link SecureRandom}. */
public final class RandomText {
    private RandomText() {
    }

    /**
     * {@code bytes} random bytes in lowercase hex.
     *
     * @param random the random source (must not be {@code null})
     * @param bytes the number of random bytes (must be greater than 0)
     * @return lowercase hexadecimal representation
     * @throws IllegalArgumentException if {@code random} is {@code null} or {@code bytes <= 0}
     */
    public static String hex(SecureRandom random, int bytes) {
        return HexFormat.of().formatHex(bytes(random, bytes));
    }

    /**
     * {@code bytes} random bytes in unpadded base64url.
     *
     * @param random the random source (must not be {@code null})
     * @param bytes the number of random bytes (must be greater than 0)
     * @return unpadded base64url representation
     * @throws IllegalArgumentException if {@code random} is {@code null} or {@code bytes <= 0}
     */
    public static String base64Url(SecureRandom random, int bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes(random, bytes));
    }

    private static byte[] bytes(@Nullable SecureRandom random, int bytes) {
        if (random == null) {
            throw new IllegalArgumentException("random must not be null.");
        }
        if (bytes <= 0) {
            throw new IllegalArgumentException("bytes must be positive: " + bytes);
        }
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return value;
    }
}
