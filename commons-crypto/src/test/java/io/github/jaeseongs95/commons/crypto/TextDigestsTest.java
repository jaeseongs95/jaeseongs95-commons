// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.base.Digests;

/** The digest of a text file is the same whatever line ends the checkout gave it; the expected values are the published SHA-256 vectors, not output of this class. */
class TextDigestsTest {
    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void aTextWithCrLfLineEndsHasTheDigestOfTheSameTextWithLf() {
        assertEquals(Digests.sha256Hex("a\nb\nc\n"), TextDigests.sha256Hex(bytes("a\r\nb\r\nc\r\n")));
        assertEquals(Digests.sha256Hex("a\nb\nc"), TextDigests.sha256Hex(bytes("a\r\nb\r\nc")), "no final line end");
    }

    @Test
    void aTextWithLfLineEndsKeepsItsPlainDigest() {
        // FIPS 180-4: SHA-256("abc"); the empty text.
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TextDigests.sha256Hex(bytes("abc")));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", TextDigests.sha256Hex(new byte[0]));
        assertEquals(Digests.sha256Hex("x\ny\n"), TextDigests.sha256Hex(bytes("x\ny\n")));
    }

    @Test
    void theCitedDigestIsTheTextDigestWithItsPrefix() {
        assertEquals("sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TextDigests.citationDigest(bytes("abc")));
        assertEquals(TextDigests.citationDigest(bytes("a\nb\n")), TextDigests.citationDigest(bytes("a\r\nb\r\n")));
    }

    @Test
    void onlyTheCrOfACrLfPairIsDropped() {
        assertArrayEquals(bytes("a\rb\n"), TextDigests.withLfLineEnds(bytes("a\rb\r\n")), "a lone CR is text, not a line end here");
        assertArrayEquals(bytes("\r\n"), TextDigests.withLfLineEnds(bytes("\r\r\n")), "one pass: the CR before the pair stays");
        assertArrayEquals(bytes("한글\n"), TextDigests.withLfLineEnds(bytes("한글\r\n")));
        assertNotEquals(TextDigests.sha256Hex(bytes("a\rb")), TextDigests.sha256Hex(bytes("a\nb")), "a stray CR is not hidden");
    }

    @Test
    void theInputIsNotChanged() {
        byte[] original = bytes("a\r\nb");
        byte[] copy = original.clone();
        byte[] withLf = TextDigests.withLfLineEnds(original);
        assertArrayEquals(bytes("a\nb"), withLf, "the line ends of the answer are changed");
        assertArrayEquals(copy, original);
    }
}
