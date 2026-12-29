// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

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
 * The additional data binds a segment to its place: the storage key of the file, the number of the segment, and a mark that says whether it is the last one. Another file's segment
 * put in, segments in another order, and a file cut short (the new last segment was not written as the last) fail their tag. The last segment is an end mark with no plain bytes,
 * which the writer adds once the whole file is checked.
 */
@RequiredArgsConstructor
@Slf4j
public class SegmentCipher {
    /** The bytes of the length prefix of a segment. */
    public static final int LENGTH_BYTES = 4;
    /** The bytes of the IV of a segment. */
    public static final int IV_BYTES = 12;
    /** The bytes of the tag of a segment. */
    public static final int TAG_BYTES = 16;
    /** What a segment costs beyond its plain bytes, the length prefix included. */
    public static final int OVERHEAD = LENGTH_BYTES + IV_BYTES + TAG_BYTES;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final SecureRandom random;

    /** The bytes of the segment, length prefix included. */
    public byte[] seal(byte[] key, String storageKey, long number, boolean last, byte[] plain) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BYTES * 8, iv));
            cipher.updateAAD(additionalData(storageKey, number, last));
            byte[] sealed = cipher.doFinal(plain);
            ByteBuffer segment = ByteBuffer.allocate(LENGTH_BYTES + IV_BYTES + sealed.length);
            segment.putInt(IV_BYTES + sealed.length).put(iv).put(sealed);
            return segment.array();
        } catch (GeneralSecurityException cause) {
            throw SegmentException.cipherFailed(cause);
        }
    }

    /**
     * The plain bytes of a segment given without its length prefix (IV, ciphertext and tag).
     *
     * @throws SegmentException {@link SegmentFailure#CORRUPTED} when the tag does not verify under this place: a changed byte, a changed order,
     *     another file's segment, a cut end
     */
    public byte[] open(byte[] key, String storageKey, long number, boolean last, byte[] body) {
        if (body.length < IV_BYTES + TAG_BYTES) {
            throw SegmentException.corrupted("segment-short");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BYTES * 8, body, 0, IV_BYTES));
            cipher.updateAAD(additionalData(storageKey, number, last));
            return cipher.doFinal(body, IV_BYTES, body.length - IV_BYTES);
        } catch (java.security.InvalidKeyException | java.security.InvalidAlgorithmParameterException | javax.crypto.NoSuchPaddingException | java.security.NoSuchAlgorithmException setup) {
            throw SegmentException.cipherFailed(setup);
        } catch (GeneralSecurityException tag) {
            // AEADBadTagException and the other failures of a segment that does not open: the file is not what was written.
            LOG.debug("A segment of {} does not open", storageKey, tag);
            throw SegmentException.corrupted("segment-tag");
        }
    }

    /** The plain length of a segment whose length prefix says {@code length}. */
    public static long plainLength(long length) {
        return length - IV_BYTES - TAG_BYTES;
    }

    private static byte[] additionalData(String storageKey, long number, boolean last) {
        byte[] key = storageKey.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(key.length + Long.BYTES + 1).put(key).putLong(number).put((byte) (last ? 1 : 0)).array();
    }
}
