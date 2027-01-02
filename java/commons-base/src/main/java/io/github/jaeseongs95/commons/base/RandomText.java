// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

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

    /**
     * {@code bytes} random bytes in unpadded base64url as characters that the caller can wipe: for a secret, of which no {@code String} is made and whose bytes are cleared
     * here.
     *
     * @param random the random source (must not be {@code null})
     * @param bytes the number of random bytes (must be greater than 0)
     * @return the characters, which the caller clears
     * @throws IllegalArgumentException if {@code random} is {@code null} or {@code bytes <= 0}
     */
    public static char[] base64UrlChars(SecureRandom random, int bytes) {
        byte[] value = bytes(random, bytes);
        byte[] encoded = Base64.getUrlEncoder().withoutPadding().encode(value);
        char[] characters = new char[encoded.length];
        for (int i = 0; i < encoded.length; i++) {
            characters[i] = (char) encoded[i];
        }
        Arrays.fill(value, (byte) 0);
        Arrays.fill(encoded, (byte) 0);
        return characters;
    }

    /**
     * A code that a person reads and types: {@code length} characters, each picked evenly from the alphabet, in groups.
     *
     * @param random the random source
     * @param alphabet the characters to pick from, without surrogates
     * @param length the number of picked characters
     * @param groupSize the number of picked characters of a group; the last group may be shorter
     * @param separator stands between the groups and is not counted in {@code length}
     * @return the code
     * @throws NullPointerException when {@code random} or {@code alphabet} is {@code null}
     * @throws IllegalArgumentException when the alphabet is empty or holds a surrogate, or {@code length} or {@code groupSize} is less than 1
     */
    public static String code(SecureRandom random, String alphabet, int length, int groupSize, char separator) {
        Objects.requireNonNull(random, "random");
        if (alphabet.isEmpty() || alphabet.chars().anyMatch(c -> Character.isSurrogate((char) c))) {
            throw new IllegalArgumentException("the alphabet must hold characters and no surrogates");
        }
        if (length < 1 || groupSize < 1) {
            throw new IllegalArgumentException("length and groupSize must be positive: " + length + ", " + groupSize);
        }
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < length; i++) {
            if (i > 0 && i % groupSize == 0) {
                code.append(separator);
            }
            code.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return code.toString();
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
