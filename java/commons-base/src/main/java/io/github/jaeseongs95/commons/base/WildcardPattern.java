// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import org.jspecify.annotations.Nullable;

/**
 * Wildcard matching of a whole text: {@code *} stands for any number of code points, none included, {@code ?} for exactly one
 * code point, and every other character for itself. There is no escape. The time is at most the product of the two lengths; no
 * regular expression is compiled.
 */
public final class WildcardPattern {

    private WildcardPattern() {
    }

    /**
     * Returns whether the whole {@code text} matches {@code pattern}.
     *
     * @param pattern the pattern
     * @param text the text
     * @return {@code true} when it matches; {@code false} when an argument is {@code null}
     */
    public static boolean matches(@Nullable String pattern, @Nullable String text) {
        if (pattern == null || text == null) {
            return false;
        }
        int inPattern = 0;
        int inText = 0;
        int afterStar = -1;
        int starTakesTo = 0;
        while (inText < text.length()) {
            int wanted = inPattern < pattern.length() ? pattern.codePointAt(inPattern) : -1;
            int found = text.codePointAt(inText);
            if (wanted == '*') {
                // Before the literal comparison: a '*' in the text must not use up the wildcard.
                afterStar = ++inPattern;
                starTakesTo = inText;
            } else if (wanted == '?' || wanted == found) {
                inPattern += Character.charCount(wanted);
                inText += Character.charCount(found);
            } else if (afterStar >= 0) {
                // The last '*' takes one more code point, and the rest of the pattern is tried again from there.
                inPattern = afterStar;
                starTakesTo += Character.charCount(text.codePointAt(starTakesTo));
                inText = starTakesTo;
            } else {
                return false;
            }
        }
        while (inPattern < pattern.length() && pattern.charAt(inPattern) == '*') {
            inPattern++;
        }
        return inPattern == pattern.length();
    }
}
