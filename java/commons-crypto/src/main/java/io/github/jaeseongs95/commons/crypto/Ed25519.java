// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * Ed25519 with the JDK's providers alone: the key pair, the signature, and the one text of each key. A public key is its X.509 {@code SubjectPublicKeyInfo} and a private key its
 * PKCS#8 form, both in standard base64. Only the canonical text is read, so that one key has one text and one fingerprint. A key that cannot be used
 * ({@link InvalidKeyException}, {@link Verdict#BAD_KEY}) is told apart from a signature that does not match, so that a wrong key in a setting is not taken for a forged message.
 * Every method throws {@link IllegalStateException} on a Java runtime without Ed25519.
 */
public final class Ed25519 {
    private static final String ALGORITHM = "Ed25519";
    /** RFC 8410: what stands before the 32 bytes of an Ed25519 key in its X.509 encoding. */
    private static final byte[] X509_PREFIX = {0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00};
    private static final int RAW_PUBLIC_KEY_BYTES = 32;
    /** What is signed to see whether two keys are a pair; the signature is not kept. */
    private static final String PAIR_PROBE = "ed25519 pair probe";
    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-f]{64}");
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private Ed25519() {
    }

    /** What the check of a signature found. */
    public enum Verdict {
        /** The signature is the key holder's signature of the data. */
        VALID,
        /** The signature does not match, or cannot be read. */
        BAD_SIGNATURE,
        /** The key is no Ed25519 public key, so nothing was checked. */
        BAD_KEY
    }

    /**
     * Makes a new key pair.
     *
     * @return the pair
     */
    public static KeyPair generateKeyPair() {
        try {
            return KeyPairGenerator.getInstance(ALGORITHM).generateKeyPair();
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("This JDK has no Ed25519 key pair generator", missing);
        }
    }

    /**
     * Signs {@code data}.
     *
     * @param data what is signed
     * @param key the private key
     * @return the 64 bytes of the signature
     * @throws IllegalArgumentException when the key cannot sign with Ed25519
     */
    public static byte[] sign(byte[] data, PrivateKey key) {
        try {
            Signature signer = signature();
            signer.initSign(key);
            signer.update(data);
            return signer.sign();
        } catch (InvalidKeyException | SignatureException unusable) {
            throw new IllegalArgumentException("The key cannot sign with Ed25519", unusable);
        }
    }

    /**
     * Checks that {@code signature} is the signature of {@code data} by the holder of {@code key}.
     *
     * @param key the public key
     * @param data what was signed
     * @param signature the signature
     * @return what was found
     * @throws NullPointerException when an argument is {@code null}
     */
    public static Verdict verify(PublicKey key, byte[] data, byte[] signature) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(signature, "signature");
        try {
            Signature verifier = signature();
            verifier.initVerify(key);
            verifier.update(data);
            return verifier.verify(signature) ? Verdict.VALID : Verdict.BAD_SIGNATURE;
        } catch (InvalidKeyException unusable) {
            return Verdict.BAD_KEY;
        } catch (SignatureException unreadable) {
            return Verdict.BAD_SIGNATURE;
        }
    }

    /**
     * Whether {@link #verify} finds the signature valid.
     *
     * @param key the public key
     * @param data what was signed
     * @param signature the signature
     * @return {@code true} for {@link Verdict#VALID}
     * @throws NullPointerException when an argument is {@code null}
     */
    public static boolean verifies(PublicKey key, byte[] data, byte[] signature) {
        return verify(key, data, signature) == Verdict.VALID;
    }

    /**
     * Checks that the two keys are one pair: a fixed message signed with the first verifies with the second.
     *
     * @param privateKey the private key
     * @param publicKey the public key
     * @throws InvalidKeyException when either is no Ed25519 key or they do not belong together
     */
    public static void requirePair(PrivateKey privateKey, PublicKey publicKey) throws InvalidKeyException {
        Objects.requireNonNull(privateKey, "privateKey");
        Objects.requireNonNull(publicKey, "publicKey");
        byte[] probe = PAIR_PROBE.getBytes(StandardCharsets.US_ASCII);
        byte[] signature;
        try {
            signature = sign(probe, privateKey);
        } catch (IllegalArgumentException notAKey) {
            throw new InvalidKeyException("The private key is no Ed25519 key", notAKey);
        }
        if (!verifies(publicKey, probe, signature)) {
            throw new InvalidKeyException("The private and the public key are not one Ed25519 pair");
        }
    }

    /**
     * Reads a public key. White space around the text is ignored.
     *
     * @param base64 the standard base64, with padding, of the key's X.509 encoding
     * @return the key
     * @throws InvalidKeyException for anything else: no text, another algorithm, a private key, trailing bytes, text that is not canonical base64
     */
    public static PublicKey publicKey(@Nullable String base64) throws InvalidKeyException {
        if (base64 == null) {
            throw new InvalidKeyException("There is no public key text");
        }
        String text = base64.strip();
        try {
            byte[] der = Base64.getDecoder().decode(text);
            PublicKey key = keyFactory().generatePublic(new X509EncodedKeySpec(der));
            if (!Arrays.equals(key.getEncoded(), der) || !encodePublicKey(key).equals(text)) {
                throw new InvalidKeyException("The text is not the canonical form of an Ed25519 public key");
            }
            return key;
        } catch (IllegalArgumentException | InvalidKeySpecException unreadable) {
            throw new InvalidKeyException("The text is no Ed25519 public key", unreadable);
        }
    }

    /**
     * Returns the text of a public key that {@link #publicKey} reads.
     *
     * @param key the key
     * @return the standard base64 of its X.509 encoding
     */
    public static String encodePublicKey(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    /**
     * Returns the fingerprint of a public key.
     *
     * @param key the key
     * @return the SHA-256 of its X.509 encoding, 64 lower-case hex characters
     */
    public static String fingerprint(PublicKey key) {
        return Digests.sha256Hex(key.getEncoded());
    }

    /**
     * Whether the text has the form {@link #fingerprint} writes.
     *
     * @param text the text
     * @return {@code true} for 64 lower-case hex characters
     */
    public static boolean isFingerprint(@Nullable String text) {
        return text != null && FINGERPRINT.matcher(text).matches();
    }

    /**
     * Reads a private key from exactly the text that {@link #encodePrivateKey} writes: white space around it is refused as well.
     *
     * @param base64 the standard base64 of the key's PKCS#8 encoding
     * @return the key
     * @throws InvalidKeyException for anything else
     */
    public static PrivateKey privateKey(@Nullable String base64) throws InvalidKeyException {
        if (base64 == null) {
            throw new InvalidKeyException("There is no private key text");
        }
        byte[] der = null;
        byte[] reencoded = null;
        try {
            der = Base64.getDecoder().decode(base64);
            PrivateKey key = keyFactory().generatePrivate(new PKCS8EncodedKeySpec(der));
            reencoded = key.getEncoded();
            if (!Arrays.equals(reencoded, der)) {
                throw new InvalidKeyException("The text is not the canonical form of an Ed25519 private key");
            }
            return key;
        } catch (IllegalArgumentException | InvalidKeySpecException unreadable) {
            throw new InvalidKeyException("The text is no Ed25519 private key", unreadable);
        } finally {
            clear(der);
            clear(reencoded);
        }
    }

    /**
     * Returns the text of a private key that {@link #privateKey} reads.
     *
     * @param key the key
     * @return the standard base64 of its PKCS#8 encoding
     * @throws InvalidKeyException when the key cannot be exported
     */
    public static String encodePrivateKey(PrivateKey key) throws InvalidKeyException {
        byte[] encoded = key.getEncoded();
        if (encoded == null || encoded.length == 0) {
            throw new InvalidKeyException("The private key cannot be exported");
        }
        try {
            return Base64.getEncoder().encodeToString(encoded);
        } finally {
            clear(encoded);
        }
    }

    /**
     * Returns the {@code x} of the OKP JSON Web Key of a public key (RFC 8037): its 32 bytes in unpadded base64url.
     *
     * @param key the key
     * @return the text
     * @throws InvalidKeyException when the key is no Ed25519 public key
     */
    public static String jwkX(PublicKey key) throws InvalidKeyException {
        if (key instanceof EdECPublicKey edwards && edwards.getParams() != null && ALGORITHM.equalsIgnoreCase(edwards.getParams().getName())) {
            byte[] spki = key.getEncoded();
            if (spki != null && spki.length == X509_PREFIX.length + RAW_PUBLIC_KEY_BYTES && Arrays.equals(spki, 0, X509_PREFIX.length, X509_PREFIX, 0, X509_PREFIX.length)) {
                return base64Url(Arrays.copyOfRange(spki, X509_PREFIX.length, spki.length));
            }
        }
        throw new InvalidKeyException("The key is no Ed25519 public key");
    }

    /**
     * Returns the canonical base64url text of {@code bytes}: no padding.
     *
     * @param bytes the bytes
     * @return the text
     */
    public static String base64Url(byte[] bytes) {
        return URL_ENCODER.encodeToString(bytes);
    }

    /**
     * Reads canonical base64url text: no padding, no other alphabet and no stray bits in the last character, so that one byte string has one text.
     *
     * @param text the text
     * @return the bytes
     * @throws IllegalArgumentException when the text is not the canonical form of any bytes
     */
    public static byte[] fromBase64Url(String text) {
        byte[] bytes = Base64.getUrlDecoder().decode(text);
        if (!base64Url(bytes).equals(text)) {
            throw new IllegalArgumentException("not canonical base64url");
        }
        return bytes;
    }

    private static Signature signature() {
        try {
            return Signature.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("This JDK has no Ed25519 signature", missing);
        }
    }

    private static KeyFactory keyFactory() {
        try {
            return KeyFactory.getInstance(ALGORITHM);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("This JDK has no Ed25519 key factory", missing);
        }
    }

    private static void clear(byte @Nullable [] secret) {
        if (secret != null) {
            Arrays.fill(secret, (byte) 0);
        }
    }
}
