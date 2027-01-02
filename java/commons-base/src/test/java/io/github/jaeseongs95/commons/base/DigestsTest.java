// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;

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
}
