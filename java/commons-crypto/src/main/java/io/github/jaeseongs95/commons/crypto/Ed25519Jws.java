// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Arrays;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * The compact JSON Web Signature with Ed25519 ({@code EdDSA}, RFC 8032 and RFC 8037), over the raw header and payload bytes and without a JSON library. A caller trusts or parses
 * the payload only after {@link #verify} returned it. The longest text that is taken is the caller's.
 */
public final class Ed25519Jws {
    private static final int SIGNATURE_BYTES = 64;

    private Ed25519Jws() {
    }

    /**
     * Gives the verifying key for the unverified header bytes (by {@code kid}, for example). This class parses no JSON, so the lookup is where the caller applies its policy for
     * headers: it returns {@code null} for a header it does not accept, such as one with a {@code crit} member it does not understand (RFC 7515 section 4.1.11) or one that names
     * its own key ({@code jku}, {@code jwk}). A key is never taken from the token.
     */
    @FunctionalInterface
    public interface KeyLookup {
        /**
         * Returns the key to verify with.
         *
         * @param headerBytes the decoded header, not yet verified
         * @return the key, or {@code null} when it is unknown, retired or the header is refused
         */
        @Nullable PublicKey resolve(byte[] headerBytes);
    }

    /**
     * The header and the payload of a text whose signature was verified.
     *
     * @param headerBytes the decoded header
     * @param payloadBytes the decoded payload
     */
    public record Verified(byte[] headerBytes, byte[] payloadBytes) {
        /** Copies the arrays. */
        public Verified {
            headerBytes = headerBytes.clone();
            payloadBytes = payloadBytes.clone();
        }

        @Override
        public byte[] headerBytes() {
            return headerBytes.clone();
        }

        @Override
        public byte[] payloadBytes() {
            return payloadBytes.clone();
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Verified that && Arrays.equals(headerBytes, that.headerBytes) && Arrays.equals(payloadBytes, that.payloadBytes);
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(headerBytes) + Arrays.hashCode(payloadBytes);
        }

        /** Shows the sizes only: a payload may carry what a log must not. */
        @Override
        public String toString() {
            return "Verified[headerBytes=" + headerBytes.length + "B, payloadBytes=" + payloadBytes.length + "B]";
        }
    }

    /**
     * Whether the text has the shape of a compact JWS ({@code a.b.c}, no part empty) and is no longer than {@code maxLength}. Nothing is verified.
     *
     * @param token the text
     * @param maxLength the most characters
     * @return {@code true} for that shape
     */
    public static boolean looksLikeCompactJws(@Nullable String token, int maxLength) {
        if (token == null || token.isEmpty() || token.length() > maxLength) {
            return false;
        }
        int first = token.indexOf('.');
        if (first <= 0) {
            return false;
        }
        int second = token.indexOf('.', first + 1);
        return second > first + 1 && second < token.length() - 1 && token.indexOf('.', second + 1) < 0;
    }

    /**
     * Signs a header and a payload.
     *
     * @param headerJson the header
     * @param payloadJson the payload
     * @param privateKey the signing key
     * @return the canonical, unpadded compact JWS
     * @throws IllegalArgumentException when the key cannot sign with Ed25519
     */
    public static String sign(byte[] headerJson, byte[] payloadJson, PrivateKey privateKey) {
        Objects.requireNonNull(headerJson, "headerJson");
        Objects.requireNonNull(payloadJson, "payloadJson");
        Objects.requireNonNull(privateKey, "privateKey");
        String signingInput = Ed25519.base64Url(headerJson) + "." + Ed25519.base64Url(payloadJson);
        return signingInput + "." + Ed25519.base64Url(Ed25519.sign(signingInput.getBytes(StandardCharsets.US_ASCII), privateKey));
    }

    /**
     * Reads and verifies a compact JWS.
     *
     * @param compact the text
     * @param maxLength the most characters that are taken
     * @param keys gives the key for the header
     * @return the header and the payload
     * @throws JwsException with the reason
     */
    public static Verified verify(String compact, int maxLength, KeyLookup keys) {
        Objects.requireNonNull(keys, "keys");
        if (!looksLikeCompactJws(compact, maxLength)) {
            throw new JwsException(JwsFailure.MALFORMED);
        }
        int first = compact.indexOf('.');
        int second = compact.indexOf('.', first + 1);
        byte[] header = decode(compact.substring(0, first));
        byte[] payload = decode(compact.substring(first + 1, second));
        byte[] signature = decode(compact.substring(second + 1));
        if (signature.length != SIGNATURE_BYTES) {
            throw new JwsException(JwsFailure.MALFORMED);
        }
        PublicKey key = keys.resolve(header.clone());
        if (key == null) {
            throw new JwsException(JwsFailure.SIGNATURE_INVALID);
        }
        return switch (Ed25519.verify(key, compact.substring(0, second).getBytes(StandardCharsets.US_ASCII), signature)) {
            case VALID -> new Verified(header, payload);
            case BAD_KEY -> throw new JwsException(JwsFailure.KEY_INVALID);
            case BAD_SIGNATURE -> throw new JwsException(JwsFailure.SIGNATURE_INVALID);
        };
    }

    private static byte[] decode(String segment) {
        try {
            return Ed25519.fromBase64Url(segment);
        } catch (IllegalArgumentException notCanonical) {
            throw new JwsException(JwsFailure.MALFORMED);
        }
    }
}
