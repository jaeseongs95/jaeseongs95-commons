// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** A text that is too long loses its end, and no half of a character is left there. */
@VeridgerKind("UNIT")
class BoundedTextTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0533")
    @CsvSource({"abc, 3, abc", "abcd, 3, abc", "ab\uD83D\uDE00, 4, ab\uD83D\uDE00", "ab\uD83D\uDE00c, 4, ab\uD83D\uDE00", "ab\uD83D\uDE00, 3, ab"})
    void theCutKeepsWholeCharactersOnly(String text, int max, String kept) {
        assertEquals(kept, BoundedText.fitting(text, max));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0534")
    @CsvSource({"abc, 3, abc", "abcd, 3, bcd", "\uD83D\uDE00ab, 4, \uD83D\uDE00ab", "c\uD83D\uDE00ab, 4, \uD83D\uDE00ab", "\uD83D\uDE00ab, 3, ab"})
    void theKeptEndHoldsWholeCharactersOnly(String text, int max, String kept) {
        assertEquals(kept, BoundedText.ending(text, max));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0535")
    void zeroNegativeOneAndNullBoundariesAreHandledSafely() {
        assertEquals("", BoundedText.fitting("abc", 0));
        assertEquals("", BoundedText.fitting("", 0));
        assertEquals("", BoundedText.ending("abc", 0));
        assertEquals("", BoundedText.ending("", 0));

        assertEquals("", BoundedText.fitting("\uD83D\uDE00", 1));
        assertEquals("", BoundedText.ending("\uD83D\uDE00", 1));
        assertEquals("", BoundedText.fitting("\uD83D\uDE00x", 1));
        assertEquals("", BoundedText.ending("x\uD83D\uDE00", 1));

        assertThrows(IllegalArgumentException.class, () -> BoundedText.fitting("abc", -1));
        assertThrows(IllegalArgumentException.class, () -> BoundedText.ending("abc", -1));
        assertThrows(NullPointerException.class, () -> BoundedText.fitting(nullValue(), 3));
        assertThrows(NullPointerException.class, () -> BoundedText.ending(nullValue(), 3));
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    // TODO-CASE the parts of a text join to the text again, end with a line where they can and never split a character
    @Test
    void thePartsOfATextEndWithALineAndKeepCharactersWhole() {
        assertEquals(List.of(), BoundedText.parts("", 2));
        assertEquals(List.of("abc"), BoundedText.parts("abc", 3));
        assertEquals(List.of("ab\n", "cd\n", "ef"), BoundedText.parts("ab\ncd\nef", 4));
        assertEquals(List.of("abc\n", "d"), BoundedText.parts("abc\nd", 4));
        assertEquals(List.of("abcd", "\n", "e"), BoundedText.parts("abcd\ne", 4));
        assertEquals(List.of("ab", "cd", "e"), BoundedText.parts("abcde", 2));
        assertEquals(List.of("a", "\uD83D\uDE00", "b"), BoundedText.parts("a\uD83D\uDE00b", 2));
        assertEquals(List.of("ab", "\uD83D\uDE00"), BoundedText.parts("ab\uD83D\uDE00", 3));
        assertThrows(IllegalArgumentException.class, () -> BoundedText.parts("abc", 1));
        assertThrows(NullPointerException.class, () -> BoundedText.parts(nullValue(), 3));
    }

    // TODO-CASE a long text with many lines is read in parts of at most the limit that give it back unchanged
    @Test
    void aLongTextIsGivenBackByItsParts() {
        StringBuilder written = new StringBuilder("# Review\n");
        for (int rule = 1; rule <= 1200; rule++) {
            written.append("Rule ").append(rule).append(": open the evidence of the claim and compare it with the record.\n");
        }
        String text = written.toString();

        List<String> parts = BoundedText.parts(text, 10_000);

        assertTrue(parts.size() > 1);
        assertEquals(text, String.join("", parts));
        for (String part : parts) {
            assertTrue(part.length() <= 10_000 && part.endsWith("\n"), part);
        }
    }
}
