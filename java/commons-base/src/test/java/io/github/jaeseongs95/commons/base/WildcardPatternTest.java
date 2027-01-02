// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the two wildcards stand for. */
@VeridgerKind("UNIT")
class WildcardPatternTest {

    // TODO-CASE A star stands for any run of characters and a question mark for one, over the whole text, and null matches nothing.
    @Test
    void starAndQuestionMark() {
        assertFalse(WildcardPattern.matches(null, "abc"));
        assertFalse(WildcardPattern.matches("abc", null));
        assertTrue(WildcardPattern.matches("a?c", "abc"));
        assertFalse(WildcardPattern.matches("a?c", "ab"));
        assertTrue(WildcardPattern.matches("repo:acme/*", "repo:acme/service"));
        assertTrue(WildcardPattern.matches("repo:acme/*:main", "repo:acme/svc:ref:main"));
        assertFalse(WildcardPattern.matches("repo:acme/*", "repo:other/service"));
        assertTrue(WildcardPattern.matches("abc**", "abc"));
        assertFalse(WildcardPattern.matches("abc*def", "abc"));
    }

    // TODO-CASE A character outside the basic plane is one character for a question mark and for a star that gives ground.
    @Test
    void aCharacterOfTwoUnitsIsOneCharacter() {
        assertTrue(WildcardPattern.matches("a?b", "a\uD83D\uDE00b"));
        assertFalse(WildcardPattern.matches("a??b", "a\uD83D\uDE00b"));
        assertTrue(WildcardPattern.matches("*\uD83D\uDE00?", "x\uD83D\uDE00y\uD83D\uDE00z"));
        assertFalse(WildcardPattern.matches("*?\uDE00", "\uD83D\uDE00"));
    }

    // TODO-CASE A star or a question mark in the text is an ordinary character there and leaves the wildcard of the pattern whole.
    @Test
    void aWildcardCharacterInTheText() {
        assertTrue(WildcardPattern.matches("*", "*a"));
        assertTrue(WildcardPattern.matches("*b", "*ab"));
        assertTrue(WildcardPattern.matches("a?", "a?"));
        assertFalse(WildcardPattern.matches("a", "*"));
    }
}
