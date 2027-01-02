// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a reader sees in a text, and what a text may not hold. */
@VeridgerKind("UNIT")
class VisibleTextTest {
    private static final String FI_LIGATURE = Character.toString(0xFB01);
    private static final String HANGUL_FILLER = Character.toString(0x3164);
    private static final String CYRILLIC_A = Character.toString(0x0430);

    /** The full-width forms of printable ASCII characters, which stand 0xFEE0 after them. */
    private static String fullWidth(String ascii) {
        return ascii.codePoints().mapToObj(code -> Character.toString(code + 0xFEE0)).collect(Collectors.joining());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0148")
    void oneLineRefusesTheDisallowedCharacters() {
        assertEquals(-1, VisibleText.firstDisallowed("구현 v1 (\uD83D\uDD12)", false));
        for (String raw : List.of("a\tb", "a\nb", "a\rb", "a\u200Bb", "\u202EAdmin", "\uFEFFAdmin", "a\uD800b", "a\uE000b",
                "a\u0378b", "a\u2028b", "a\u2029b", "a\u0085b")) {
            assertTrue(VisibleText.firstDisallowed(VisibleText.normalize(raw, false), false) >= 0, raw);
        }
        assertEquals(0x202E, VisibleText.firstDisallowed("\u202EAdmin", false));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0149")
    void controlCharactersAreFoundAtTheEdges() {
        for (String raw : List.of("\t", "\n", "\u000B", "\u000C", "\u001C", "\u001F", "abc\u000B", "\u001Fabc", " \t ")) {
            assertTrue(VisibleText.firstDisallowed(VisibleText.normalize(raw, false), false) >= 0, raw);
        }
        for (String raw : List.of("\u000B", "\u001Fabc", "abc\u000C", "a\u0000")) {
            assertTrue(VisibleText.firstDisallowed(VisibleText.normalize(raw, true), true) >= 0, raw);
        }
        assertEquals("\n\tabc\n", VisibleText.normalize("\n\tabc\r\n", true));
        assertEquals("a\rb", VisibleText.normalize("a\rb", false));
        assertEquals(-1, VisibleText.firstDisallowed("\n\tabc\n", true));
        assertEquals("abc", VisibleText.stripEdges("\n\tabc\n"));
        assertFalse(VisibleText.hasVisibleGlyph("\t\n \n"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0150")
    void blankAndEdges() {
        String hangulFiller = Character.toString(0x3164);
        String fillers = hangulFiller + Character.toString(0x115F) + Character.toString(0x1160)
                + Character.toString(0xFFA0);
        for (String raw : List.of("", " ", "\u00A0\u202F", "\u2007", "\u3000", fillers, Character.toString(0x2800), "\u034F",
                Character.toString(0x1D159), Character.toString(0x13441) + Character.toString(0x13442), "\u0301", Character.toString(0xFE0F))) {
            assertFalse(VisibleText.hasVisibleGlyph(raw), raw);
        }
        assertFalse(VisibleText.hasVisibleGlyph(null));
        assertEquals("", VisibleText.stripEdges(null));
        assertEquals("Alpha", VisibleText.stripEdges("\u00A0\u3000Alpha" + hangulFiller));
        assertEquals("É", VisibleText.normalize("E\u0301", false));
        assertTrue(VisibleText.isBlankOrControl(0x07));
        assertTrue(VisibleText.isBlankOrControl(0x3164));
        assertFalse(VisibleText.isBlankOrControl('a'));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0151")
    void visibleLengthCountsWhatIsSeen() {
        String hangulFiller = Character.toString(0x3164);
        assertEquals(0, VisibleText.visibleLength(""));
        assertEquals(0, VisibleText.visibleLength(hangulFiller.repeat(5)));
        assertEquals(17, VisibleText.visibleLength("line one\nline two"));
        assertEquals(3, VisibleText.visibleLength("a" + hangulFiller.repeat(20) + "b"));
        assertEquals(1, VisibleText.visibleLength("a" + "\u0302\u0323".repeat(10)));
        assertEquals(2, VisibleText.visibleLength("\uD83D\uDE80\uD83D\uDE80"));
        assertEquals("a b", VisibleText.collapseInvisibleRuns(" a" + hangulFiller.repeat(3) + " b "));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0152")
    void tokenOfAClosedSet() {
        String hangulFiller = Character.toString(0x3164);
        assertEquals("", VisibleText.token(null));
        assertEquals("", VisibleText.token("\u00A0" + hangulFiller));
        assertEquals("ACTIVE", VisibleText.token("\u00A0ACTIVE" + hangulFiller));
        assertEquals("\tACTIVE", VisibleText.token("\tACTIVE"));
        assertEquals("\u202EACTIVE", VisibleText.token("\u202EACTIVE"));
        assertEquals("\t", VisibleText.token("\t"), "a control character names no token, not even the empty one");
    }

    // TODO-CASE a text is cleaned in the order line breaks, dropped characters, NFC and edges, and is never cut
    @Test
    void cleanKeepsTheVisibleTextAndCutsNothing() {
        assertNull(VisibleText.clean(null, false));
        assertNull(VisibleText.clean("\u200B \u00A0" + HANGUL_FILLER, false));
        assertEquals("abcdef", VisibleText.clean(" ".repeat(9) + "abcdef", false));
        assertEquals("abc", VisibleText.clean("\u0007".repeat(9) + "abc", false));
        assertEquals("abcd efg", VisibleText.clean("abcd efg", false));
        assertEquals("é".repeat(6), VisibleText.clean("e\u0301".repeat(6), false));
        assertEquals("é", VisibleText.clean("e\u200B\u0301", false));
        assertEquals("a  b c", VisibleText.clean("a\r\nb\tc", false));
        assertEquals("a\nb\nc\td", VisibleText.clean("a\r\nb\rc\td\u0000", true));
        String longText = "\uD83D\uDE80".repeat(100_000);
        assertEquals(longText, VisibleText.clean(longText, false));
    }

    // TODO-CASE a code point is named with at least four hex digits
    @Test
    void aCodePointIsNamedByItsHexDigits() {
        assertEquals("U+0007", VisibleText.codePointName(7));
        assertEquals("U+202E", VisibleText.codePointName(0x202E));
        assertEquals("U+1F600", VisibleText.codePointName(0x1F600));
    }

    // TODO-CASE names that differ only in case, white space or compatibility forms have one key, names of other letters do not
    @Test
    void aNameKeyIgnoresCaseSpaceAndCompatibilityForms() {
        assertEquals("abc def", VisibleText.nameKey(" " + fullWidth("Abc") + "\u3000\u00A0" + fullWidth("DEF") + " "));
        assertEquals("file 1", VisibleText.nameKey(FI_LIGATURE + "le\t" + fullWidth("1")));
        assertEquals("a b", VisibleText.nameKey("a" + HANGUL_FILLER + "b"));
        assertEquals("", VisibleText.nameKey(null));
        assertEquals("", VisibleText.nameKey("\u00A0" + HANGUL_FILLER));
        assertEquals("", VisibleText.nameKey("\u0301"));
        assertNotEquals(VisibleText.nameKey("a"), VisibleText.nameKey(CYRILLIC_A));
    }
}
