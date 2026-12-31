// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

/**
 * The nonce of a page's Content-Security-Policy: 18 random bytes from a {@link SecureRandom}, standard Base64. A nonce a script could guess would let a script that is
 * not the page's own run, so it is not drawn from a generator meant for speed.
 */
public class CspNonce {
    private static final int BYTES = 18;

    private final SecureRandom random;

    /**
     * Creates a CSP nonce generator backed by {@code random}.
     *
     * @param random the generator the nonces are drawn from
     * @throws NullPointerException when {@code random} is null
     */
    public CspNonce(SecureRandom random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * Draws 18 random bytes and encodes them as a 24-character standard Base64 CSP nonce.
     *
     * @return a fresh Base64-encoded CSP nonce
     */
    public String next() {
        byte[] bytes = new byte[BYTES];
        random.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
