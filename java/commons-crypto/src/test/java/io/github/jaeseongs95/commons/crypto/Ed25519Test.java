// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.EdECPoint;
import java.security.spec.NamedParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.crypto.Ed25519.Verdict;
import org.veridger.adapter.junit5.VeridgerKind;

/** The Ed25519 signature and the one text of each key. */
@VeridgerKind("SEC")
class Ed25519Test {
    private static final byte[] DATA = "signed bytes".getBytes(StandardCharsets.UTF_8);
    private static final KeyPair SIGNER = Ed25519.generateKeyPair();
    private static final KeyPair OTHER_SIGNER = Ed25519.generateKeyPair();
    /** A key of another algorithm. */
    private static final KeyPair FOREIGN = pair("EC");

    private static KeyPair pair(String algorithm) {
        try {
            return KeyPairGenerator.getInstance(algorithm).generateKeyPair();
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    // TODO-CASE Canonical base64url text is read back to its bytes.
    @Test
    void canonicalBase64UrlIsReadAndWritten() {
        assertArrayEquals(new byte[] {'a'}, Ed25519.fromBase64Url("YQ"));
        assertArrayEquals(new byte[0], Ed25519.fromBase64Url(""));
        assertEquals("-_8", Ed25519.base64Url(new byte[] {(byte) 0xfb, (byte) 0xff}));
    }

    // TODO-CASE Padding, stray bits, the other alphabet, a space and a lone character are not canonical base64url.
    @ParameterizedTest
    @ValueSource(strings = {"YQ==", "YR", "Y+8", "Y/8", "Y Q", "Y"})
    void otherTextsAreNotCanonical(String text) {
        assertThrows(IllegalArgumentException.class, () -> Ed25519.fromBase64Url(text));
    }

    // TODO-CASE A signature verifies under its key; a wrong signature is told apart from a key that cannot be used.
    @Test
    void aWrongSignatureAndAWrongKeyAreToldApart() {
        byte[] signature = Ed25519.sign(DATA, SIGNER.getPrivate());

        assertEquals(Verdict.VALID, Ed25519.verify(SIGNER.getPublic(), DATA, signature));
        assertTrue(Ed25519.verifies(SIGNER.getPublic(), DATA, signature));
        assertEquals(Verdict.BAD_SIGNATURE, Ed25519.verify(OTHER_SIGNER.getPublic(), DATA, signature));
        assertEquals(Verdict.BAD_SIGNATURE, Ed25519.verify(SIGNER.getPublic(), "other".getBytes(StandardCharsets.UTF_8), signature));
        assertEquals(Verdict.BAD_SIGNATURE, Ed25519.verify(SIGNER.getPublic(), DATA, new byte[3]));
        assertEquals(Verdict.BAD_KEY, Ed25519.verify(FOREIGN.getPublic(), DATA, signature));
        assertFalse(Ed25519.verifies(FOREIGN.getPublic(), DATA, signature));
        assertThrows(IllegalArgumentException.class, () -> Ed25519.sign(DATA, FOREIGN.getPrivate()));
        assertThrows(NullPointerException.class, () -> Ed25519.verify(nullValue(), DATA, signature));
        assertThrows(NullPointerException.class, () -> Ed25519.verify(SIGNER.getPublic(), nullValue(), signature));
        assertThrows(NullPointerException.class, () -> Ed25519.verify(SIGNER.getPublic(), DATA, nullValue()));
    }

    // TODO-CASE The two keys of one pair are a pair; keys of two pairs or of another algorithm are not.
    @Test
    void aPairIsCheckedBySigning() {
        assertDoesNotThrow(() -> Ed25519.requirePair(SIGNER.getPrivate(), SIGNER.getPublic()));
        assertThrows(InvalidKeyException.class, () -> Ed25519.requirePair(SIGNER.getPrivate(), OTHER_SIGNER.getPublic()));
        assertThrows(InvalidKeyException.class, () -> Ed25519.requirePair(OTHER_SIGNER.getPrivate(), SIGNER.getPublic()));
        assertThrows(InvalidKeyException.class, () -> Ed25519.requirePair(FOREIGN.getPrivate(), SIGNER.getPublic()));
        assertThrows(InvalidKeyException.class, () -> Ed25519.requirePair(SIGNER.getPrivate(), FOREIGN.getPublic()));
    }

    // TODO-CASE A public key is its X.509 DER in standard base64 and reads back, white space around it ignored.
    @Test
    void aPublicKeyRoundTrips() throws InvalidKeyException {
        PublicKey key = SIGNER.getPublic();
        String text = Ed25519.encodePublicKey(key);

        assertArrayEquals(key.getEncoded(), Base64.getDecoder().decode(text));
        assertEquals(44, Base64.getDecoder().decode(text).length);
        assertEquals(key, Ed25519.publicKey(text));
        assertEquals(key, Ed25519.publicKey("  " + text + "\n"));
        assertEquals(text, Ed25519.encodePublicKey(Ed25519.publicKey(" " + text + " ")));
    }

    // TODO-CASE The fingerprint is the SHA-256 of the DER bytes in 64 lower-case hex characters.
    @Test
    void theFingerprintAndItsForm() throws NoSuchAlgorithmException {
        String fingerprint = Ed25519.fingerprint(SIGNER.getPublic());

        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(SIGNER.getPublic().getEncoded())), fingerprint);
        assertNotEquals(fingerprint, Ed25519.fingerprint(OTHER_SIGNER.getPublic()));
        assertTrue(Ed25519.isFingerprint(fingerprint));
        for (String other : Arrays.asList(fingerprint.toUpperCase(Locale.ROOT), fingerprint.substring(1), fingerprint + "0", "g" + fingerprint.substring(1), "", null)) {
            assertFalse(Ed25519.isFingerprint(other), other);
        }
    }

    /** The text of the key with another last character before the padding: the bits it changes are the ones a decoder leaves out. */
    private static String withUnusedBits(String canonical) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        int last = canonical.indexOf('=') - 1;
        return canonical.substring(0, last) + alphabet.charAt(alphabet.indexOf(canonical.charAt(last)) + 1) + "=";
    }

    static Stream<String> invalidPublicKeys() {
        byte[] valid = SIGNER.getPublic().getEncoded();
        String canonical = Ed25519.encodePublicKey(SIGNER.getPublic());
        return Stream.of("", "not base64!", "not a key", withUnusedBits(canonical), canonical.replace("=", ""),
                Base64.getEncoder().encodeToString(new byte[] {1, 2, 3}),
                Base64.getEncoder().encodeToString(Arrays.copyOf(valid, valid.length + 1)),
                Base64.getEncoder().encodeToString(Arrays.copyOf(valid, valid.length - 1)),
                Base64.getEncoder().encodeToString(SIGNER.getPrivate().getEncoded()),
                Base64.getEncoder().encodeToString(pair("X25519").getPublic().getEncoded()),
                Base64.getEncoder().encodeToString(FOREIGN.getPublic().getEncoded()));
    }

    // TODO-CASE Anything that is not a canonical Ed25519 public key is an invalid key.
    @ParameterizedTest
    @MethodSource("invalidPublicKeys")
    void anInvalidPublicKeyIsRefused(String text) {
        assertThrows(InvalidKeyException.class, () -> Ed25519.publicKey(text));
    }

    // TODO-CASE No key text is an invalid key.
    @ParameterizedTest
    @NullSource
    void noKeyTextIsRefused(String none) {
        assertThrows(InvalidKeyException.class, () -> Ed25519.publicKey(none));
        assertThrows(InvalidKeyException.class, () -> Ed25519.privateKey(none));
    }

    // TODO-CASE A private key round trips through its one text; other texts and other keys are refused.
    @Test
    void aPrivateKeyHasOneText() throws InvalidKeyException {
        String encoded = Ed25519.encodePrivateKey(SIGNER.getPrivate());
        byte[] longer = Arrays.copyOf(SIGNER.getPrivate().getEncoded(), SIGNER.getPrivate().getEncoded().length + 1);

        assertArrayEquals(SIGNER.getPrivate().getEncoded(), Ed25519.privateKey(encoded).getEncoded());
        for (String other : new String[] {"not-base64!", Base64.getEncoder().encodeToString(longer),
                Base64.getEncoder().encodeToString(FOREIGN.getPrivate().getEncoded()), " " + encoded, encoded + "\n", encoded + " ", "\t" + encoded,
                encoded + "=", encoded.substring(0, 8) + "\n" + encoded.substring(8)}) {
            assertThrows(InvalidKeyException.class, () -> Ed25519.privateKey(other), other);
        }
        assertThrows(InvalidKeyException.class, () -> Ed25519.encodePrivateKey(privateKey(null)));
        assertThrows(InvalidKeyException.class, () -> Ed25519.encodePrivateKey(privateKey(new byte[0])));
    }

    // TODO-CASE The JWK x is the raw 32-byte key, and no other key has one.
    @Test
    void theJwkXIsTheRawKeyOfAnEd25519KeyOnly() throws InvalidKeyException {
        EdECPublicKey real = (EdECPublicKey) SIGNER.getPublic();
        PublicKey x25519 = pair("X25519").getPublic();

        assertArrayEquals(Arrays.copyOfRange(real.getEncoded(), 12, 44), Base64.getUrlDecoder().decode(Ed25519.jwkX(real)));
        for (PublicKey other : new PublicKey[] {FOREIGN.getPublic(), x25519, pair("Ed448").getPublic(), publicKey(null, real.getEncoded(), real.getPoint()),
                publicKey(NamedParameterSpec.ED25519, null, real.getPoint()), publicKey(NamedParameterSpec.ED25519, new byte[43], real.getPoint()),
                publicKey(NamedParameterSpec.ED25519, x25519.getEncoded(), real.getPoint())}) {
            assertThrows(InvalidKeyException.class, () -> Ed25519.jwkX(other));
        }
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    private static EdECPublicKey publicKey(@Nullable NamedParameterSpec params, byte @Nullable [] encoded, EdECPoint point) {
        return new EdECPublicKey() {
            @Override
            public @Nullable NamedParameterSpec getParams() {
                return params;
            }

            @Override
            public EdECPoint getPoint() {
                return point;
            }

            @Override
            public String getAlgorithm() {
                return "EdDSA";
            }

            @Override
            public String getFormat() {
                return "X.509";
            }

            @Override
            public byte @Nullable [] getEncoded() {
                return encoded == null ? null : encoded.clone();
            }
        };
    }

    private static PrivateKey privateKey(byte @Nullable [] encoded) {
        return new PrivateKey() {
            @Override
            public String getAlgorithm() {
                return "EdDSA";
            }

            @Override
            public String getFormat() {
                return "PKCS#8";
            }

            @Override
            public byte @Nullable [] getEncoded() {
                return encoded == null ? null : encoded.clone();
            }
        };
    }
}
