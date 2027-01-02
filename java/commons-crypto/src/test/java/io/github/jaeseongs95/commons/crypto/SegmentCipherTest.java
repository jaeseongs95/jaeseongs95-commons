// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import javax.crypto.AEADBadTagException;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * One segment of an encrypted file, with the real JDK cipher.
 *
 * <h2>Test cases</h2>
 * <pre>
 * s1  segment format     a segment is a 4-byte big-endian length, a 12-byte IV, the ciphertext and a 16-byte tag; the length counts what follows it; the end mark has no plain bytes
 * s2  fresh IV           two seals of the same plain bytes under the same place differ, in the IV and in the ciphertext
 * s3  AAD binds place    the storage key, the number of the segment and the last mark are authenticated: another value opens nothing (CORRUPTED, reason segment-tag)
 * s4  changed byte        one changed bit in the IV, the ciphertext or the tag does not open
 * s5  wrong key           another key does not open
 * s6  short body          a body shorter than IV and tag is CORRUPTED, reason segment-short
 * s7  round trip          plain bytes of 0, 1 and the largest chunk (262144 bytes) come back
 * s8  stored bytes        segments written with a given key, IV and place are these bytes, whoever wrote them
 * s9  storage key         a key that UTF-8 cannot say is refused
 * </pre>
 */
@VeridgerKind("SEC")
class SegmentCipherTest {
    private static final byte[] STORAGE_KEY = SegmentCipher.aadPrefix("0123456789abcdef0123456789abcdef");
    private static final int KEY_BYTES = 32;
    private static final int LARGEST_CHUNK = 262144;
    private static final int IV_FROM = SegmentCipher.LENGTH_BYTES;
    private static final int CIPHERTEXT_FROM = SegmentCipher.LENGTH_BYTES + SegmentCipher.IV_BYTES;

    private final SecureRandom random = new SecureRandom();
    private final SegmentCipher cipher = new SegmentCipher(random);

    private SecretKey key() {
        byte[] key = new byte[KEY_BYTES];
        random.nextBytes(key);
        return new SecretKeySpec(key, "AES");
    }

    /** A key with these encoded bytes, or with none that can be read; {@code SecretKeySpec} takes neither an empty key nor no bytes. */
    private record EncodedKey(byte @Nullable [] encoded) implements SecretKey {
        @Override
        public String getAlgorithm() {
            return "AES";
        }

        @Override
        public String getFormat() {
            return "RAW";
        }

        @Override
        public byte @Nullable [] getEncoded() {
            return encoded == null ? null : encoded.clone();
        }
    }

    private byte[] plain(int length) {
        byte[] plain = new byte[length];
        random.nextBytes(plain);
        return plain;
    }

    private static byte[] body(byte[] segment) {
        return Arrays.copyOfRange(segment, SegmentCipher.LENGTH_BYTES, segment.length);
    }

    private static void assertCorrupted(String reason, Runnable open) {
        SegmentException failure = assertThrows(SegmentException.class, open::run);
        assertEquals(SegmentFailure.CORRUPTED, failure.failure());
        assertEquals(reason, failure.reason());
        if ("segment-tag".equals(reason)) {
            assertInstanceOf(AEADBadTagException.class, failure.getCause());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0229")
    void aSegmentIsALengthAnIvTheCiphertextAndATag() {
        SecretKey key = key();
        byte[] plain = plain(100);
        byte[] segment = cipher.seal(key, STORAGE_KEY, 3, false, plain);

        assertEquals(SegmentCipher.LENGTH_BYTES + SegmentCipher.IV_BYTES + plain.length + SegmentCipher.TAG_BYTES, segment.length);
        assertEquals(SegmentCipher.OVERHEAD + plain.length, segment.length, "what a segment costs beyond its plain bytes is the length prefix, the IV and the tag");
        assertEquals(segment.length - SegmentCipher.LENGTH_BYTES, ByteBuffer.wrap(segment).getInt(), "the length counts the IV, the ciphertext and the tag, not itself");
        assertEquals(4 + 12 + 16, SegmentCipher.OVERHEAD, "a 4-byte length, a 12-byte IV and a 16-byte tag");
        assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 3, false, body(segment)));
        assertFalse(SegmentCipherTest.contains(segment, plain), "the plain bytes are not in the segment");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0230")
    void everySealMakesANewIvAndSoANewCiphertext() {
        SecretKey key = key();
        byte[] plain = plain(64);
        byte[] first = cipher.seal(key, STORAGE_KEY, 0, false, plain);
        byte[] second = cipher.seal(key, STORAGE_KEY, 0, false, plain);

        assertFalse(Arrays.equals(Arrays.copyOfRange(first, IV_FROM, CIPHERTEXT_FROM), Arrays.copyOfRange(second, IV_FROM, CIPHERTEXT_FROM)), "the IV is new for each segment");
        assertFalse(Arrays.equals(first, second));
        assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 0, false, body(first)));
        assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 0, false, body(second)));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0231")
    void theAdditionalDataBindsTheStorageKeyTheNumberAndTheLastMark() {
        SecretKey key = key();
        byte[] plain = plain(40);
        byte[] body = body(cipher.seal(key, STORAGE_KEY, 2, false, plain));

        assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 2, false, body), "control: its own place opens it");
        assertCorrupted("segment-tag", () -> cipher.open(key, SegmentCipher.aadPrefix("fedcba9876543210fedcba9876543210"), 2, false, body)); // another file's place
        assertCorrupted("segment-tag", () -> cipher.open(key, STORAGE_KEY, 3, false, body)); // another number: segments in another order
        assertCorrupted("segment-tag", () -> cipher.open(key, STORAGE_KEY, 1, false, body));
        assertCorrupted("segment-tag", () -> cipher.open(key, STORAGE_KEY, 2, true, body)); // a segment is not the end mark of a file cut short at it
        byte[] mark = body(cipher.seal(key, STORAGE_KEY, 2, true, new byte[0]));
        assertCorrupted("segment-tag", () -> cipher.open(key, STORAGE_KEY, 2, false, mark)); // an end mark is not a data segment
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0232")
    void aChangedByteInTheIvTheCiphertextOrTheTagDoesNotOpen() {
        SecretKey key = key();
        byte[] segment = cipher.seal(key, STORAGE_KEY, 0, false, plain(50));
        int[] places = {IV_FROM, CIPHERTEXT_FROM, CIPHERTEXT_FROM + 49, segment.length - 1};

        for (int place : places) {
            byte[] changed = flipped(segment, place);
            assertCorrupted("segment-tag", () -> cipher.open(key, STORAGE_KEY, 0, false, body(changed)));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0233")
    void anotherKeyDoesNotOpenASegment() {
        byte[] body = body(cipher.seal(key(), STORAGE_KEY, 0, false, plain(10)));

        assertCorrupted("segment-tag", () -> cipher.open(key(), STORAGE_KEY, 0, false, body));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0234")
    void aBodyShorterThanTheIvAndTheTagIsRefusedAsShort() {
        SecretKey key = key();

        assertCorrupted("segment-short", () -> cipher.open(key, STORAGE_KEY, 0, false, new byte[SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES - 1]));
        assertCorrupted("segment-short", () -> cipher.open(key, STORAGE_KEY, 0, false, new byte[0]));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0235")
    void plainBytesOfAnyLengthUpToTheLargestChunkComeBack() {
        SecretKey key = key();
        int[] lengths = {0, 1, 255, 256, LARGEST_CHUNK};

        for (int length : lengths) {
            byte[] plain = plain(length);
            byte[] segment = cipher.seal(key, STORAGE_KEY, 7, false, plain);
            assertEquals(SegmentCipher.OVERHEAD + length, segment.length);
            assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 7, false, body(segment)), "length " + length);
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0009")
    @ValueSource(ints = {0, 16, 24, 31, 33})
    void nonAes256KeyLengthsFailWithCipherFailedAndInvalidKeyCause(int length) {
        SecretKey wrongKey = new EncodedKey(new byte[length]);
        byte[] body = new byte[SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES];

        SegmentException onSeal = assertThrows(SegmentException.class, () -> cipher.seal(wrongKey, STORAGE_KEY, 0, false, new byte[1]));
        assertEquals(SegmentFailure.CIPHER_FAILED, onSeal.failure());
        assertNull(onSeal.reason());
        assertInstanceOf(InvalidKeyException.class, onSeal.getCause());

        SegmentException onOpen = assertThrows(SegmentException.class, () -> cipher.open(wrongKey, STORAGE_KEY, 0, false, body));
        assertEquals(SegmentFailure.CIPHER_FAILED, onOpen.failure());
        assertNull(onOpen.reason());
        assertInstanceOf(InvalidKeyException.class, onOpen.getCause());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0242")
    void aKeyTheCipherCannotUseIsACipherFailureAndNotACorruptedFile() {
        SecretKey wrongSize = new SecretKeySpec(new byte[5], "AES");
        byte[] body = new byte[SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES];

        for (SegmentException failure : Arrays.asList(assertThrows(SegmentException.class, () -> cipher.seal(wrongSize, STORAGE_KEY, 0, false, new byte[1])),
                assertThrows(SegmentException.class, () -> cipher.open(wrongSize, STORAGE_KEY, 0, false, body)))) {
            assertEquals(SegmentFailure.CIPHER_FAILED, failure.failure());
            assertNull(failure.reason());
            assertEquals("CIPHER_FAILED", failure.getMessage());
            assertInstanceOf(InvalidKeyException.class, failure.getCause());
        }
    }

    // TODO-CASE A key whose bytes cannot be read is a cipher failure, and the copy of a key that is looked at is overwritten.
    @Test
    void aKeyWithoutAnEncodedFormIsRefusedAndTheCopyThatIsLookedAtIsOverwritten() {
        SecretKey hidden = new EncodedKey(null);
        assertEquals(SegmentFailure.CIPHER_FAILED, assertThrows(SegmentException.class, () -> cipher.seal(hidden, STORAGE_KEY, 0, false, new byte[1])).failure());

        byte[] raw = key().getEncoded();
        List<byte[]> handedOut = new ArrayList<>();
        SecretKey key = new SecretKey() {
            @Override
            public String getAlgorithm() {
                return "AES";
            }

            @Override
            public String getFormat() {
                return "RAW";
            }

            @Override
            public byte[] getEncoded() {
                byte[] copy = raw.clone();
                handedOut.add(copy);
                return copy;
            }
        };
        cipher.seal(key, STORAGE_KEY, 0, false, new byte[1]);
        assertArrayEquals(new byte[KEY_BYTES], handedOut.getFirst(), "the first copy is the one the length is read from");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0236")
    void plainLengthValidatesMinimumOverhead() {
        assertEquals(0L, SegmentCipher.plainLength(SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES));
        assertEquals(100L, SegmentCipher.plainLength(100L + SegmentCipher.IV_BYTES + SegmentCipher.TAG_BYTES));
        assertEquals(Long.MAX_VALUE - SegmentCipher.IV_BYTES - SegmentCipher.TAG_BYTES, SegmentCipher.plainLength(Long.MAX_VALUE));

        for (long invalid : new long[] {27L, 0L, -1L, Long.MIN_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> SegmentCipher.plainLength(invalid), "length " + invalid);
        }
    }

    /**
     * The bytes on disk, computed apart from this class from the documented layout (AES-256-GCM over the storage key in ASCII, the segment number and the last mark): a file written
     * before opens as long as these hold.
     */
    @Test
    @VeridgerCase("CF-TC-SEC-0070")
    void theBytesOfASegmentOnDiskAreFixed() {
        byte[] keyBytes = new byte[KEY_BYTES];
        for (int i = 0; i < keyBytes.length; i++) {
            keyBytes[i] = (byte) i;
        }
        SecretKey key = new SecretKeySpec(keyBytes, "AES");
        SegmentCipher fixedIv = new SegmentCipher(new SecureRandom() {
            @Override
            public void nextBytes(byte[] bytes) {
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = (byte) (100 + i);
                }
            }
        });
        byte[] data = HexFormat.of().parseHex("0000002f6465666768696a6b6c6d6e6f3b7eb90b1c8722be4e0e3e81b445088436a775bf9c937ce3232ace6c29e5db5038bb40");
        byte[] mark = HexFormat.of().parseHex("0000001c6465666768696a6b6c6d6e6f61adcf2e2a4e1bbea1cc00ab37f2e935");
        byte[] plain = "segment plain bytes".getBytes(StandardCharsets.US_ASCII);

        assertArrayEquals(data, fixedIv.seal(key, STORAGE_KEY, 3, false, plain));
        assertArrayEquals(mark, fixedIv.seal(key, STORAGE_KEY, 4, true, new byte[0]));
        assertArrayEquals(plain, cipher.open(key, STORAGE_KEY, 3, false, body(data)));
        assertArrayEquals(new byte[0], cipher.open(key, STORAGE_KEY, 4, true, body(mark)));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0071")
    void aStorageKeyThatUtf8CannotSayIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> SegmentCipher.aadPrefix("key\uD800"));
        assertThrows(IllegalArgumentException.class, () -> SegmentCipher.aadPrefix("\uDC00key"));
        assertArrayEquals("key?".getBytes(StandardCharsets.US_ASCII), SegmentCipher.aadPrefix("key?"));
    }

    /** The bytes with one bit of the byte at {@code index} changed. */
    private static byte[] flipped(byte[] bytes, int index) {
        byte[] changed = bytes.clone();
        changed[index] = (byte) (changed[index] ^ 0x01);
        return changed;
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        for (int start = 0; start + needle.length <= haystack.length; start++) {
            if (Arrays.equals(haystack, start, start + needle.length, needle, 0, needle.length)) {
                return true;
            }
        }
        return false;
    }
}
