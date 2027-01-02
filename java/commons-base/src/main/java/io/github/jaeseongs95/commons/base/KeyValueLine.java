// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * One line of {@code name=value} pairs, such as the detail of a row of an audit trail. A name is a lower-case ASCII letter followed by letters, digits and underscores. A value
 * that a person typed can hold anything that such a line is made of, so it stands in it as {@link #quoted}, and nothing in it reads as the next pair.
 */
public final class KeyValueLine {

    /**
     * One {@code name=value} of a line; a text that is no such line is one value with an empty name.
     *
     * @param name the name
     * @param value the value, a quoted one as the text it quotes
     */
    public record Pair(String name, String value) {
    }

    private static final Pattern NAME = Pattern.compile("([a-z][a-z0-9_]*)=");
    private static final Pattern NEXT_PAIR = Pattern.compile(" (?=[a-z][a-z0-9_]*=)");

    private KeyValueLine() {
    }

    /**
     * The pairs of a stored line, in their order. A quoted value is given as the text it quotes, to the end when the line was cut before its closing quote.
     *
     * @param line the line, or {@code null}
     * @param toEndNames the names whose value is a text a person typed, stored unquoted as the last of its line
     * @return the pairs, empty for {@code null} and the empty line
     * @throws NullPointerException when {@code toEndNames} is {@code null}
     */
    public static List<Pair> pairs(@Nullable String line, Set<String> toEndNames) {
        Objects.requireNonNull(toEndNames, "toEndNames");
        if (line == null || line.isEmpty()) {
            return List.of();
        }
        List<Pair> pairs = new ArrayList<>();
        Matcher name = NAME.matcher(line);
        int at = 0;
        while (at < line.length()) {
            if (!name.region(at, line.length()).lookingAt()) {
                return List.of(new Pair("", line));
            }
            String key = name.group(1);
            int from = name.end();
            int end = line.length();
            if (toEndNames.contains(key)) {
                pairs.add(new Pair(key, line.substring(from)));
            } else if (line.startsWith("\"", from)) {
                StringBuilder value = new StringBuilder();
                end = unquote(line, from + 1, value);
                if (end < line.length() && line.charAt(end) != ' ') {
                    return List.of(new Pair("", line));
                }
                pairs.add(new Pair(key, value.toString()));
            } else {
                Matcher next = NEXT_PAIR.matcher(line);
                if (next.find(from)) {
                    end = next.start();
                }
                pairs.add(new Pair(key, line.substring(from, end)));
            }
            at = end + 1;
        }
        return List.copyOf(pairs);
    }

    /**
     * The text in double quotes, with a backslash before a quote and a backslash of its own; a character that a text of one line may not hold
     * ({@link VisibleText#isDisallowedSingleLine}) stands as its escape of four hexadecimal digits.
     *
     * @param text the text
     * @return the quoted text
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static String quoted(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int length = Character.charCount(cp);
            if (cp == '"' || cp == '\\') {
                out.append('\\').append((char) cp);
            } else if (VisibleText.isDisallowedSingleLine(cp)) {
                text.substring(i, i + length).chars().forEach(unit -> out.append(String.format(Locale.ROOT, "\\u%04X", unit)));
            } else {
                out.appendCodePoint(cp);
            }
            i += length;
        }
        return out.append('"').toString();
    }

    /** Appends the text quoted from {@code from} on to {@code out}; returns the position after its closing quote. */
    private static int unquote(String line, int from, StringBuilder out) {
        int i = from;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '"') {
                return i + 1;
            }
            if (c != '\\' || i + 1 == line.length()) {
                out.append(c);
                i++;
            } else if (line.charAt(i + 1) == 'u' && i + 6 <= line.length() && isHex(line, i + 2, i + 6)) {
                out.append((char) HexFormat.fromHexDigits(line, i + 2, i + 6));
                i += 6;
            } else {
                out.append(line.charAt(i + 1));
                i += 2;
            }
        }
        return i;
    }

    private static boolean isHex(String text, int from, int to) {
        return text.substring(from, to).chars().allMatch(HexFormat::isHexDigit);
    }
}
