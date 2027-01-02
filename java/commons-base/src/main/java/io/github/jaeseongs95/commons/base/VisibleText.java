// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.text.Normalizer;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * Unicode rules of what a reader sees in a text a person typed: which characters are invisible at its edges, whether it shows anything at all, and which characters a text may
 * not hold. How long a field is and how a refusal is worded are the caller's.
 *
 * <p>Invisible at an edge are all Unicode white space, the space separators ({@code Zs}, the no-break spaces among them), the Hangul fillers (U+115F, U+1160, U+3164, U+FFA0),
 * the Braille pattern blank (U+2800) and the combining grapheme joiner (U+034F). A visible glyph is none of these, no combining mark ({@code Mn}, {@code Me}) and not one of the
 * blank signs U+1D159, U+13441 and U+13442.
 */
public final class VisibleText {
    private VisibleText() {
    }

    /**
     * The text with CR LF and CR as LF when it holds many lines, in Unicode NFC; a CR of a one-line text stays, to be refused by the caller.
     *
     * @param raw the text
     * @param multiLine whether the text holds many lines
     * @return the normalized text
     * @throws NullPointerException when {@code raw} is {@code null}
     */
    public static String normalize(String raw, boolean multiLine) {
        String lines = multiLine ? raw.replace("\r\n", "\n").replace('\r', '\n') : raw;
        return Normalizer.normalize(lines, Normalizer.Form.NFC);
    }

    /**
     * The text made to fit a field instead of refused, for a text that did not come from its author's hand (a row of an older version, a scanned source): a field of one line
     * turns CR, LF and TAB into spaces, the characters the field may not hold are dropped, the rest is put in Unicode NFC and loses its invisible edges. Nothing is cut: how long
     * a field may be is the caller's to judge.
     *
     * @param raw the text, or {@code null}
     * @param multiLine whether the field holds many lines
     * @return the cleaned text, or {@code null} when {@code raw} is {@code null} or no visible glyph is left
     */
    public static @Nullable String clean(@Nullable String raw, boolean multiLine) {
        if (raw == null) {
            return null;
        }
        String lines = multiLine ? normalize(raw, true) : raw.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        StringBuilder kept = new StringBuilder(lines.length());
        lines.codePoints().filter(cp -> !(multiLine ? isDisallowedMultiLine(cp) : isDisallowedSingleLine(cp))).forEach(kept::appendCodePoint);
        String text = stripEdges(normalize(kept.toString(), multiLine));
        return hasVisibleGlyph(text) ? text : null;
    }

    /**
     * The code point as {@code U+XXXX}, to name a character that a field may not hold.
     *
     * @param cp the code point
     * @return its name, with at least four hex digits
     */
    public static String codePointName(int cp) {
        return String.format(Locale.ROOT, "U+%04X", cp);
    }

    /**
     * The key under which a name is unique, insensitive to case, white space and the compatibility forms of Unicode. NFKC makes the forms of one letter (fullwidth and halfwidth
     * letters and digits, ligatures) one name, every run of invisible characters becomes one space, the edges are trimmed and the letters are lower case by
     * {@link Locale#ROOT}. Letters of different scripts that only look alike (the Latin and the Cyrillic small a) stay different names. The name is expected to hold no character
     * that a one-line field may not hold ({@link #firstDisallowed}).
     *
     * @param name the name, or {@code null}
     * @return the key, empty for {@code null} and for a name that shows nothing
     */
    public static String nameKey(@Nullable String name) {
        if (name == null) {
            return "";
        }
        // the fillers go first: NFKC turns a Hangul filler into a letter that takes part in a syllable
        String collapsed = collapseInvisibleRuns(Normalizer.normalize(collapseInvisibleRuns(name), Normalizer.Form.NFKC));
        if (!hasVisibleGlyph(collapsed)) {
            return "";
        }
        // lower case may leave a sequence that has a composed form
        return Normalizer.normalize(collapsed.toLowerCase(Locale.ROOT), Normalizer.Form.NFKC);
    }

    /**
     * Whether a code point is an invisible white space or blank filler, which is trimmed at the edges of a text.
     *
     * @param cp the code point
     * @return {@code true} if a reader sees nothing of it
     */
    public static boolean isInvisibleEdge(int cp) {
        return Character.isWhitespace(cp)
                || Character.getType(cp) == Character.SPACE_SEPARATOR
                || cp == 0x3164 // HANGUL FILLER
                || cp == 0x115F // HANGUL CHOSEONG FILLER
                || cp == 0x1160 // HANGUL JUNGSEONG FILLER
                || cp == 0xFFA0 // HALFWIDTH HANGUL FILLER
                || cp == 0x2800 // BRAILLE PATTERN BLANK
                || cp == 0x034F; // COMBINING GRAPHEME JOINER
    }

    /**
     * Whether a code point is an {@link #isInvisibleEdge} or any control character: what a text that a program reads, such as a URL, may carry unseen around its words.
     *
     * @param cp the code point
     * @return {@code true} if it is invisible or a control character
     */
    public static boolean isBlankOrControl(int cp) {
        return isInvisibleEdge(cp) || Character.isISOControl(cp);
    }

    /**
     * Trims leading and trailing invisible edge characters, whole code points at a time. The edge characters include the white space control characters (TAB, LF, CR, VT,
     * FF and U+001C to U+001F): a caller that refuses control characters checks them first ({@link #firstDisallowed}).
     *
     * @param text the text, or {@code null}
     * @return the trimmed text, empty for {@code null}
     */
    public static String stripEdges(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int len = text.length();
        int start = 0;
        while (start < len) {
            int cp = text.codePointAt(start);
            if (!isInvisibleEdge(cp)) {
                break;
            }
            start += Character.charCount(cp);
        }
        int end = len;
        while (end > start) {
            int cp = text.codePointBefore(end);
            if (!isInvisibleEdge(cp)) {
                break;
            }
            end -= Character.charCount(cp);
        }
        return text.substring(start, end);
    }

    /**
     * Whether a text has at least one visible base glyph: one that is not white space, a blank filler, a combining mark ({@code Mn} or {@code Me}, the variation
     * selectors among them) or the blank sign of a script.
     *
     * @param text the text, or {@code null}
     * @return {@code true} if a reader sees something
     */
    public static boolean hasVisibleGlyph(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (!isInvisibleEdge(cp) && showsByItself(cp)) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    /**
     * Whether {@code cp} shows something of its own: a combining mark or a variation selector shows on the glyph before it, if at
     * all, and a blank sign shows nothing. Such a sign is no {@link #isInvisibleEdge}: it stands for itself in a notation, so it
     * is kept beside other text, and only a text of nothing else is blank.
     */
    private static boolean showsByItself(int cp) {
        int type = Character.getType(cp);
        return type != Character.NON_SPACING_MARK && type != Character.ENCLOSING_MARK
                && cp != 0x1D159 // MUSICAL SYMBOL NULL NOTEHEAD
                && cp != 0x13441 // EGYPTIAN HIEROGLYPH FULL BLANK
                && cp != 0x13442; // EGYPTIAN HIEROGLYPH HALF BLANK
    }

    /**
     * How many characters of a text a reader sees, for a field with a least length: a run of invisible characters ({@link #isInvisibleEdge}) between two glyphs counts
     * once, as the gap it shows, and a combining mark or variation selector not at all, so that a short text cannot be filled up with characters nobody sees.
     *
     * @param text the text
     * @return the number of visible characters
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static int visibleLength(String text) {
        String collapsed = collapseInvisibleRuns(text);
        return (int) collapsed.codePoints().filter(VisibleText::showsByItself).count();
    }

    /**
     * Collapses each run of invisible edge characters to one ASCII space and trims both ends.
     *
     * @param text the text
     * @return the collapsed text
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static String collapseInvisibleRuns(String text) {
        String stripped = stripEdges(text);
        if (stripped.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(stripped.length());
        boolean inRun = false;
        for (int i = 0; i < stripped.length(); ) {
            int cp = stripped.codePointAt(i);
            if (isInvisibleEdge(cp)) {
                if (!inRun) {
                    out.append(' ');
                    inRun = true;
                }
            } else {
                out.appendCodePoint(cp);
                inRun = false;
            }
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    /**
     * The text to look a token of a closed set up by: without its invisible edges, empty when it has no visible glyph. A text that holds a character no one-line field
     * may hold is returned as it is, so that it names no token instead of being cleaned.
     *
     * @param raw the text, or {@code null}
     * @return the text to look up
     */
    public static String token(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        if (firstDisallowed(raw, false) >= 0) {
            return raw;
        }
        return hasVisibleGlyph(raw) ? stripEdges(raw) : "";
    }

    /**
     * Whether a code point may not stand in a text of one line: a control, format or bidi, surrogate, unassigned or private-use character, or a line or paragraph
     * separator.
     *
     * @param cp the code point
     * @return {@code true} if it is not allowed
     */
    public static boolean isDisallowedSingleLine(int cp) {
        int type = Character.getType(cp);
        return type == Character.CONTROL || type == Character.FORMAT || type == Character.SURROGATE
                || type == Character.UNASSIGNED || type == Character.PRIVATE_USE
                || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
    }

    /**
     * As {@link #isDisallowedSingleLine(int)}, except that LF and TAB are allowed.
     *
     * @param cp the code point
     * @return {@code true} if it is not allowed
     */
    public static boolean isDisallowedMultiLine(int cp) {
        if (cp == '\n' || cp == '\t') {
            return false;
        }
        return isDisallowedSingleLine(cp);
    }

    /**
     * The first code point of a text that a field of this kind may not hold ({@link #isDisallowedSingleLine} or {@link #isDisallowedMultiLine}).
     *
     * @param text the text
     * @param multiLine whether the field holds many lines
     * @return the code point, or {@code -1} when there is none
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static int firstDisallowed(String text, boolean multiLine) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (multiLine ? isDisallowedMultiLine(cp) : isDisallowedSingleLine(cp)) {
                return cp;
            }
            i += Character.charCount(cp);
        }
        return -1;
    }
}
