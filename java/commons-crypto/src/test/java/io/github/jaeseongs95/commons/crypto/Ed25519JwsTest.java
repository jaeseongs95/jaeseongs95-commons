// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The compact Ed25519 JWS. */
@VeridgerKind("SEC")
class Ed25519JwsTest {
    private static final int MAX = 4096;
    private static final byte[] HEADER = "{\"alg\":\"EdDSA\",\"typ\":\"at+jwt\",\"kid\":\"k1\"}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] PAYLOAD = "{\"sub\":\"subject-one\",\"exp\":1800000000}".getBytes(StandardCharsets.UTF_8);
    private static final KeyPair SIGNER = Ed25519.generateKeyPair();
    private static final KeyPair OTHER_SIGNER = Ed25519.generateKeyPair();
    private static final String SIGNED = Ed25519Jws.sign(HEADER, PAYLOAD, SIGNER.getPrivate());

    private static String segment(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void assertRefused(JwsFailure reason, String compact, Ed25519Jws.KeyLookup keys) {
        assertEquals(reason, assertThrows(JwsException.class, () -> Ed25519Jws.verify(compact, MAX, keys)).failure());
    }

    // TODO-CASE A signed JWS is three canonical segments, verifies and gives back header and payload; its text form shows neither.
    @Test
    void signAndVerifyKeepHeaderAndPayload() {
        Ed25519Jws.Verified verified = Ed25519Jws.verify(SIGNED, MAX, _ -> SIGNER.getPublic());

        String[] parts = SIGNED.split("\\.", -1);
        assertEquals(3, parts.length);
        assertEquals(segment(HEADER), parts[0]);
        assertEquals(segment(PAYLOAD), parts[1]);
        assertTrue(Ed25519Jws.looksLikeCompactJws(SIGNED, MAX));
        assertArrayEquals(HEADER, verified.headerBytes());
        assertArrayEquals(PAYLOAD, verified.payloadBytes());
        assertFalse(verified.toString().contains("subject-one"));
        assertTrue(verified.toString().contains(HEADER.length + "B"));
    }

    // TODO-CASE A changed payload, another key, no key and a key of another algorithm are refused with their reasons.
    @Test
    void aChangedPayloadAndWrongKeysAreRefused() throws NoSuchAlgorithmException {
        String[] parts = SIGNED.split("\\.");
        String tampered = parts[0] + "." + segment("{\"sub\":\"subject-two\"}".getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
        KeyPair foreign = KeyPairGenerator.getInstance("EC").generateKeyPair();

        assertRefused(JwsFailure.SIGNATURE_INVALID, tampered, _ -> SIGNER.getPublic());
        assertRefused(JwsFailure.SIGNATURE_INVALID, SIGNED, _ -> OTHER_SIGNER.getPublic());
        assertRefused(JwsFailure.SIGNATURE_INVALID, SIGNED, _ -> null);
        assertRefused(JwsFailure.KEY_INVALID, SIGNED, _ -> foreign.getPublic());
        assertThrows(IllegalArgumentException.class, () -> Ed25519Jws.sign(HEADER, PAYLOAD, foreign.getPrivate()));
    }

    // TODO-CASE A text that is not three non-empty unpadded segments is malformed.
    @ParameterizedTest
    @ValueSource(strings = {"", "opaque-token-value", "a.b", "a.b.c.d", ".b.c", "a..c", "a.b.", "a=.b.c", "a.b.c=", "=QQ.QQ.QQ"})
    void malformedTextsAreRefused(String bad) {
        assertRefused(JwsFailure.MALFORMED, bad, _ -> SIGNER.getPublic());
    }

    // TODO-CASE The shape check takes exactly three non-empty segments of at most the caller's length.
    @Test
    void theShapeCheckAtItsBoundaries() {
        String longest = "a".repeat(MAX - 4) + ".b.c";

        assertTrue(Ed25519Jws.looksLikeCompactJws("a.b.c", MAX));
        assertTrue(Ed25519Jws.looksLikeCompactJws(longest, MAX));
        assertFalse(Ed25519Jws.looksLikeCompactJws("a" + longest, MAX));
        for (@Nullable String other : new @Nullable String[] {null, "", ".b.c", "a..c", "a.b.", "a.b.c.d", "a.b", "abc"}) {
            assertFalse(Ed25519Jws.looksLikeCompactJws(other, MAX), other);
        }
        assertEquals(JwsFailure.MALFORMED, assertThrows(JwsException.class, () -> Ed25519Jws.verify(SIGNED, SIGNED.length() - 1, _ -> SIGNER.getPublic())).failure());
    }

    // TODO-CASE A short signature, a non-canonical segment and a stray bit in the signature are malformed.
    @Test
    void aShortSignatureOrANonCanonicalSegmentIsMalformed() {
        String shortSignature = SIGNED.substring(0, SIGNED.lastIndexOf('.') + 1) + segment(new byte[32]);
        // "QQ" is one byte; "QR" decodes to the same byte but is not its canonical text
        String nonCanonical = "QR" + SIGNED.substring(SIGNED.indexOf('.'));
        // the last character of a 64-byte signature carries 4 bits of padding: flipping the lowest gives the same bytes in a non-canonical text
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        String strayBit = SIGNED.substring(0, SIGNED.length() - 1) + alphabet.charAt(alphabet.indexOf(SIGNED.charAt(SIGNED.length() - 1)) ^ 1);

        assertRefused(JwsFailure.MALFORMED, shortSignature, _ -> SIGNER.getPublic());
        assertRefused(JwsFailure.MALFORMED, nonCanonical, _ -> SIGNER.getPublic());
        assertRefused(JwsFailure.MALFORMED, strayBit, _ -> SIGNER.getPublic());
    }

    // TODO-CASE Verified values are equal, with equal hash codes, exactly when their header and payload bytes are.
    @Test
    void verifiedValuesAreEqualByTheirBytes() {
        byte[] otherPayload = "{\"n\":2}".getBytes(StandardCharsets.UTF_8);
        byte[] otherHeader = "{\"alg\":\"EdDSA\",\"k\":1}".getBytes(StandardCharsets.UTF_8);
        Ed25519Jws.Verified first = verified(HEADER, PAYLOAD);
        Ed25519Jws.Verified again = verified(HEADER, PAYLOAD);
        Ed25519Jws.Verified swapped = verified(PAYLOAD, HEADER);

        assertEquals(first, again);
        assertEquals(first.hashCode(), again.hashCode());
        assertNotEquals(first, verified(HEADER, otherPayload));
        assertNotEquals(first, verified(otherHeader, PAYLOAD));
        assertNotEquals(first, swapped);
        assertNotEquals(first, new Object());
        assertNotEquals(first.hashCode(), swapped.hashCode());
        assertNotEquals(first.hashCode(), verified(HEADER, otherPayload).hashCode());
    }

    private static Ed25519Jws.Verified verified(byte[] header, byte[] payload) {
        return Ed25519Jws.verify(Ed25519Jws.sign(header, payload, SIGNER.getPrivate()), MAX, _ -> SIGNER.getPublic());
    }
}
