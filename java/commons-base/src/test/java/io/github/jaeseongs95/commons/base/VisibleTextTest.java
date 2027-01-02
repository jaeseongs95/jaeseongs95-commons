// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a reader sees in a text, and what a text may not hold. */
@VeridgerKind("UNIT")
class VisibleTextTest {
    // TODO-CASE A text of one line may not hold control, format, surrogate, private-use, unassigned or separator characters.
    @Test
    void oneLineRefusesTheDisallowedCharacters() {
        assertEquals(-1, VisibleText.firstDisallowed("구현 v1 (\uD83D\uDD12)", false));
        for (String raw : List.of("a\tb", "a\nb", "a\rb", "a\u200Bb", "\u202EAdmin", "\uFEFFAdmin", "a\uD800b", "a\uE000b",
                "a\u0378b", "a\u2028b", "a\u2029b", "a\u0085b")) {
            assertTrue(VisibleText.firstDisallowed(VisibleText.normalize(raw, false), false) >= 0, raw);
        }
        assertEquals(0x202E, VisibleText.firstDisallowed("\u202EAdmin", false));
    }

    // TODO-CASE A control character alone or at an edge is found before anything is trimmed, and a text of many lines may hold LF and TAB.
    @Test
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

    // TODO-CASE White space, fillers, blank signs, combining marks and variation selectors alone show nothing; edges are trimmed and the text is composed.
    @Test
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

    // TODO-CASE The visible length counts a run of invisible characters once and a combining mark not at all.
    @Test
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

    // TODO-CASE A token is looked up without its invisible edges; a text with a character that is not allowed stays as it is.
    @Test
    void tokenOfAClosedSet() {
        String hangulFiller = Character.toString(0x3164);
        assertEquals("", VisibleText.token(null));
        assertEquals("", VisibleText.token("\u00A0" + hangulFiller));
        assertEquals("ACTIVE", VisibleText.token("\u00A0ACTIVE" + hangulFiller));
        assertEquals("\tACTIVE", VisibleText.token("\tACTIVE"));
        assertEquals("\u202EACTIVE", VisibleText.token("\u202EACTIVE"));
        assertEquals("\t", VisibleText.token("\t"), "a control character names no token, not even the empty one");
    }
}
