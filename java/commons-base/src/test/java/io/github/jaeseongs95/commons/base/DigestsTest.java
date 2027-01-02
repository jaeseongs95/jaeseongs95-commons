// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The one digest helper. The expected values are the published test vectors (FIPS 180-4 for SHA-256, RFC 4231 case 2 for HMAC-SHA256), not output of this class. */
@VeridgerKind("UNIT")
class DigestsTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0536")
    void sha256OfTheTextIsTheStandardVectorInLowerCaseHex() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Digests.sha256Hex("abc"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Digests.sha256Hex(""));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0537")
    void sha256TakesTheUtf8BytesOfTheText() {
        String korean = "한글";
        assertEquals(HexFormat.of().formatHex(Digests.sha256(korean.getBytes(StandardCharsets.UTF_8))), Digests.sha256Hex(korean));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0538")
    void hmacOfTheStandardVectorIsTheOneTheRfcPublishes() {
        byte[] key = "Jefe".getBytes(StandardCharsets.UTF_8);
        byte[] data = "what do ya want for nothing?".getBytes(StandardCharsets.UTF_8);
        String expected = "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843";
        assertEquals(expected, HexFormat.of().formatHex(Digests.hmacSha256(key, data)));
        assertEquals(expected, Digests.hmacSha256Hex(SecretValue.of("Jefe"), "what do ya want for nothing?"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0539")
    void sha256OfBytesAndOfAStreamAreTheStandardVectors() throws IOException {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Digests.sha256Hex("abc".getBytes(StandardCharsets.US_ASCII)));
        // FIPS 180-4's long message: one million 'a', which is read in more than one block.
        byte[] million = new byte[1_000_000];
        Arrays.fill(million, (byte) 'a');
        assertEquals("cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", HexFormat.of().formatHex(Digests.sha256(new ByteArrayInputStream(million))));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", HexFormat.of().formatHex(Digests.sha256(InputStream.nullInputStream())));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0053")
    void theStreamedDigestIsTheDigestOfTheWholeBytes() throws IOException {
        byte[] full = "streamed-digest-check".getBytes(StandardCharsets.UTF_8);
        IllegalStateException failure = new IllegalStateException("boom");

        assertEquals(Digests.sha256Hex(full), Digests.stream(out -> {
            out.write(full, 0, 8);
            out.write(full, 8, full.length - 8);
        }));
        assertEquals(Digests.sha256Hex(new byte[0]), Digests.stream(_ -> {
        }));
        assertSame(failure, assertThrows(IllegalStateException.class, () -> Digests.stream(_ -> {
            throw failure;
        })));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0540")
    void hmacOverPartsIsTheHmacOverTheirConcatenation() {
        byte[] key = {1, 2, 3};
        byte[] host = "claude".getBytes(StandardCharsets.UTF_8);
        byte[] id = "session-1".getBytes(StandardCharsets.UTF_8);
        byte[] joined = "claude\0session-1".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(Digests.hmacSha256(key, joined), Digests.hmacSha256(key, host, new byte[] {0}, id));
    }

    // TODO-CASE texts that differ only in unpaired surrogates have digests and tags of their own
    @Test
    void textsWithUnpairedSurrogatesKeepDigestsOfTheirOwn() {
        List<String> texts = List.of("a\uD800", "a\uD801", "a\uDC00", "a?", "a\uFFFD", "a\uD800\uDC00", "a\uDC00\uD800");
        SecretValue key = SecretValue.of("key");

        assertEquals(texts.size(), texts.stream().map(Digests::sha256Hex).distinct().count());
        assertEquals(texts.size(), texts.stream().map(text -> Digests.hmacSha256Hex(key, text)).distinct().count());
    }

    // TODO-CASE the bytes of a text are its UTF-8, with three bytes for a surrogate that stands alone
    @Test
    void theBytesOfATextAreItsUtf8AndThreeForALoneSurrogate() {
        assertArrayEquals("a한\uD83D\uDE00".getBytes(StandardCharsets.UTF_8), Digests.textBytes("a한\uD83D\uDE00"));
        assertArrayEquals(new byte[] {'a', (byte) 0xED, (byte) 0xA0, (byte) 0x80, 'b'}, Digests.textBytes("a\uD800b"));
        assertArrayEquals(new byte[] {(byte) 0xED, (byte) 0xBF, (byte) 0xBF}, Digests.textBytes("\uDFFF"));
    }

    // TODO-CASE a copy gives the digest of the bytes that the target took and leaves the target open
    @Test
    void aCopyDigestsWhatTheTargetTook() throws IOException {
        byte[] full = "copied-and-digested".getBytes(StandardCharsets.UTF_8);
        boolean[] closed = new boolean[1];
        ByteArrayOutputStream target = new ByteArrayOutputStream() {
            @Override
            public void close() {
                closed[0] = true;
            }
        };

        String digest = Digests.copy(out -> {
            out.write(full[0]);
            out.write(full, 1, full.length - 1);
            out.close();
        }, target);

        assertEquals(Digests.sha256Hex(full), digest);
        assertArrayEquals(full, target.toByteArray());
        assertFalse(closed[0]);
    }

    // TODO-CASE a failure of the target is told from a failure of the source, also when the source hides it
    @Test
    void aFailureToWriteIsNoFailureToRead() throws IOException {
        IOException full = new IOException("no space");
        try (OutputStream target = new OutputStream() {
                @Override
                public void write(int value) throws IOException {
                    throw full;
                }
        }) {
            assertSame(full, assertThrows(Digests.TargetWriteException.class, () -> Digests.copy(out -> out.write(1), target)).getCause());
            assertSame(full, assertThrows(Digests.TargetWriteException.class, () -> Digests.copy(out -> {
                try {
                    out.write(1);
                } catch (IOException swallowed) {
                    assertSame(full, swallowed.getCause());
                }
            }, target)).getCause());
            IllegalStateException wrapped = new IllegalStateException("read failed");
            Digests.TargetWriteException told = assertThrows(Digests.TargetWriteException.class, () -> Digests.copy(out -> {
                try {
                    out.write(1);
                } catch (IOException failure) {
                    throw wrapped;
                }
            }, target));
            assertSame(wrapped, told.getSuppressed()[0]);
        }
        IOException unreadable = new IOException("unreadable");
        assertSame(unreadable, assertThrows(IOException.class, () -> Digests.copy(_ -> {
            throw unreadable;
        }, OutputStream.nullOutputStream())));
    }
}
