// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * One segment of an encrypted file: AES-256-GCM through the JDK's {@code AES/GCM/NoPadding}, no vendor library. A caller writes one chunk as one segment. A segment on disk is
 *
 * <pre>
 * 4 bytes   the length of what follows (IV + ciphertext + tag), big-endian
 * 12 bytes  IV, new for each segment
 * n bytes   ciphertext
 * 16 bytes  tag
 * </pre>
 *
 * The additional data binds a segment to its place: a prefix that names the file ({@link #aadPrefix} of its storage key), the number of the segment (8 bytes, big-endian), and a byte
 * that says whether it is the last one. Another file's segment
 * put in, segments in another order, and a file cut short (the new last segment was not written as the last) fail their tag. The last segment is an end mark with no plain bytes,
 * which the writer adds once the whole file is checked.
 */
public final class SegmentCipher {
    /** The required AES-256 key size in bytes. */
    public static final int KEY_BYTES = 32;
    /** The bytes of the length prefix of a segment. */
    public static final int LENGTH_BYTES = 4;
    /** The bytes of the IV of a segment. */
    public static final int IV_BYTES = 12;
    /** The bytes of the tag of a segment. */
    public static final int TAG_BYTES = 16;
    /** What a segment costs beyond its plain bytes, the length prefix included. */
    public static final int OVERHEAD = LENGTH_BYTES + IV_BYTES + TAG_BYTES;
    private static final int TAG_BITS = TAG_BYTES * 8;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final SecureRandom random;

    /**
     * Creates a segment cipher using {@code random} to generate fresh per-segment IVs.
     *
     * @param random the {@link SecureRandom} source for IV generation
     * @throws NullPointerException when {@code random} is {@code null}
     */
    public SegmentCipher(SecureRandom random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * The part of the additional data that names a file: the UTF-8 bytes of its storage key. A caller that writes or reads many segments of one file computes it once.
     *
     * @param storageKey the file's storage key
     * @return the bytes
     * @throws NullPointerException when {@code storageKey} is {@code null}
     * @throws IllegalArgumentException when {@code storageKey} has an unpaired surrogate, which UTF-8 cannot say and a lenient encoder would replace by the byte of another key
     */
    public static byte[] aadPrefix(String storageKey) {
        Objects.requireNonNull(storageKey, "storageKey");
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(storageKey));
            byte[] prefix = new byte[encoded.remaining()];
            encoded.get(prefix);
            return prefix;
        } catch (CharacterCodingException invalid) {
            throw new IllegalArgumentException("A storage key must be valid UTF-16 without unpaired surrogates", invalid);
        }
    }

    /**
     * Seals one chunk into a length-prefixed encrypted segment.
     *
     * @param key the AES key of 32 bytes (AES-256), whose encoded form can be read
     * @param prefix the bytes that name the file in the additional data ({@link #aadPrefix})
     * @param number the zero-based segment sequence number bound in AAD
     * @param last whether this segment is the final end-mark segment
     * @param plain the plaintext chunk bytes
     * @return the length-prefixed segment bytes ({@code length || iv || ciphertext || tag})
     * @throws NullPointerException when {@code key}, {@code prefix}, or {@code plain} is {@code null}
     * @throws SegmentException with {@link SegmentFailure#CIPHER_FAILED} when {@code key} is not 32 bytes or encryption fails
     */
    public byte[] seal(SecretKey key, byte[] prefix, long number, boolean last, byte[] plain) {
        requireAes256(key);
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(plain, "plain");
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(additionalData(prefix, number, last));
            byte[] sealed = cipher.doFinal(plain);
            long bodyLength = (long) IV_BYTES + sealed.length;
            long totalLength = LENGTH_BYTES + bodyLength;
            if (totalLength > Integer.MAX_VALUE) {
                throw SegmentException.cipherFailed(new IllegalArgumentException("Segment exceeds maximum size: " + totalLength));
            }
            ByteBuffer segment = ByteBuffer.allocate((int) totalLength);
            segment.putInt((int) bodyLength).put(iv).put(sealed);
            return segment.array();
        } catch (GeneralSecurityException cause) {
            throw SegmentException.cipherFailed(cause);
        }
    }

    /**
     * Opens a segment body (without its 4-byte length prefix) and verifies its authentication tag.
     *
     * @param key the AES key of 32 bytes (AES-256), whose encoded form can be read
     * @param prefix the bytes that name the file in the additional data ({@link #aadPrefix})
     * @param number the zero-based segment sequence number bound in AAD
     * @param last whether this segment is expected to be the final end-mark segment
     * @param body the segment body ({@code iv || ciphertext || tag})
     * @return the decrypted plaintext bytes
     * @throws NullPointerException when {@code key}, {@code prefix}, or {@code body} is {@code null}
     * @throws SegmentException with {@link SegmentFailure#CIPHER_FAILED} when {@code key} is not 32 bytes or cipher setup fails,
     *     or {@link SegmentFailure#CORRUPTED} when {@code body} is too short or the tag does not verify under this place
     */
    public byte[] open(SecretKey key, byte[] prefix, long number, boolean last, byte[] body) {
        requireAes256(key);
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(body, "body");
        if (body.length < IV_BYTES + TAG_BYTES) {
            throw SegmentException.corrupted("segment-short", null);
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, body, 0, IV_BYTES));
            cipher.updateAAD(additionalData(prefix, number, last));
            return cipher.doFinal(body, IV_BYTES, body.length - IV_BYTES);
        } catch (InvalidKeyException | java.security.InvalidAlgorithmParameterException | javax.crypto.NoSuchPaddingException | java.security.NoSuchAlgorithmException setup) {
            throw SegmentException.cipherFailed(setup);
        } catch (GeneralSecurityException tag) {
            // AEADBadTagException and the other failures of a segment that does not open: the file is not what was written.
            throw SegmentException.corrupted("segment-tag", tag);
        }
    }

    /**
     * Computes the plaintext length of a segment whose body length prefix is {@code length}.
     *
     * @param length the body length (IV + ciphertext + tag), at least {@code IV_BYTES + TAG_BYTES}
     * @return the plaintext byte length ({@code length - IV_BYTES - TAG_BYTES})
     * @throws IllegalArgumentException when {@code length < IV_BYTES + TAG_BYTES}
     */
    public static long plainLength(long length) {
        if (length < IV_BYTES + TAG_BYTES) {
            throw new IllegalArgumentException("Segment length must be at least " + (IV_BYTES + TAG_BYTES) + ": " + length);
        }
        return length - IV_BYTES - TAG_BYTES;
    }

    /** The JDK's cipher takes a key of 16 or 24 bytes as a weaker AES, so the length is looked at here. The copy that is looked at is overwritten. */
    private static void requireAes256(SecretKey key) {
        Objects.requireNonNull(key, "key");
        byte[] encoded = key.getEncoded();
        int length = 0;
        if (encoded != null) {
            length = encoded.length;
            Arrays.fill(encoded, (byte) 0);
        }
        if (length != KEY_BYTES) {
            throw SegmentException.cipherFailed(new InvalidKeyException("AES-256 requires a " + KEY_BYTES + "-byte key, got " + length));
        }
    }

    private static byte[] additionalData(byte[] prefix, long number, boolean last) {
        return ByteBuffer.allocate(prefix.length + Long.BYTES + 1).put(prefix).putLong(number).put((byte) (last ? 1 : 0)).array();
    }
}
