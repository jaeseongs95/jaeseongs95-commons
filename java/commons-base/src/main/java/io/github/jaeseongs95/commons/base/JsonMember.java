// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Finds one member of a JSON object in its text, for a program that hands messages on as they are and has no JSON library. It does not check that the text is JSON; it gives a
 * value only when the object is closed and nothing but white space follows it, so that a message that was cut gives none.
 */
public final class JsonMember {

    private static final int HEX_DIGITS = 4;
    private static final int HEX = 16;

    private JsonMember() {
    }

    /**
     * The text of the value of a member of the object itself, not of an object inside it. The name is found however the object writes it, also with escapes; of two members of one
     * name the first counts.
     *
     * @param object the text
     * @param name the name of the member
     * @return the value as it stands in the text, or {@code null} when the object has no such member, the value is missing or the text is no whole object
     */
    public static @Nullable String of(String object, String name) {
        int at = afterBlank(object, 0);
        if (at >= object.length() || object.charAt(at) != '{') {
            return null;
        }
        int depth = 0;
        int valueStart = -1;
        String value = null;
        while (at < object.length()) {
            char next = object.charAt(at);
            if (next == '"') {
                int end = endOfText(object, at);
                int colon = depth == 1 && valueStart < 0 ? colonAfter(object, end) : -1;
                if (colon >= 0 && Objects.equals(name, unescaped(object, at + 1, end - 1))) {
                    valueStart = colon + 1;
                }
                at = Math.max(end, colon + 1);
                continue;
            }
            if (next == '{' || next == '[') {
                depth++;
            } else if (next == '}' || next == ']') {
                depth--;
            }
            if (value == null && valueStart >= 0 && (depth == 0 || depth == 1 && next == ',')) {
                value = object.substring(valueStart, at).strip();
            }
            if (depth == 0) {
                boolean whole = next == '}' && afterBlank(object, at + 1) == object.length();
                return whole && value != null && !value.isEmpty() ? value : null;
            }
            at++;
        }
        return null;
    }

    /**
     * Whether two values are the same one: texts can be written with other escapes.
     *
     * @param one a value as {@link #of} gives it, or {@code null}
     * @param other the other one
     * @return whether they are the same; a text is never the same as a number
     */
    public static boolean same(@Nullable String one, @Nullable String other) {
        return Objects.equals(plain(one), plain(other));
    }

    /**
     * A value with the escapes of a text resolved.
     *
     * @param value a value as {@link #of} gives it, or {@code null}
     * @return the value; a text keeps its quotation marks, so that it is never taken for a number
     */
    public static @Nullable String plain(@Nullable String value) {
        return value == null || !value.startsWith("\"") ? value : unescaped(value, 0, value.length());
    }

    private static String unescaped(String text, int from, int to) {
        String part = text.substring(from, Math.max(from, to));
        if (part.indexOf('\\') < 0) {
            return part;
        }
        StringBuilder plain = new StringBuilder(part.length());
        int at = 0;
        while (at < part.length()) {
            char next = part.charAt(at++);
            if (next != '\\' || at == part.length()) {
                plain.append(next);
                continue;
            }
            char escaped = part.charAt(at++);
            if (escaped != 'u') {
                plain.append(switch (escaped) {
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    default -> escaped;
                });
                continue;
            }
            int code = hex(part, at);
            if (code < 0) {
                // no escape of JSON: what is written stands for itself
                plain.append(next).append(escaped);
                continue;
            }
            plain.append((char) code);
            at += HEX_DIGITS;
        }
        return plain.toString();
    }

    /** The number of the four hex digits at this place, or -1 if there are none. */
    private static int hex(String text, int start) {
        if (start + HEX_DIGITS > text.length()) {
            return -1;
        }
        int code = 0;
        for (int at = start; at < start + HEX_DIGITS; at++) {
            int digit = Character.digit(text.charAt(at), HEX);
            if (digit < 0) {
                return -1;
            }
            code = code * HEX + digit;
        }
        return code;
    }

    /** Where the JSON text that begins at this quotation mark is over. */
    private static int endOfText(String object, int start) {
        int at = start + 1;
        while (at < object.length() && object.charAt(at) != '"') {
            at += object.charAt(at) == '\\' ? 2 : 1;
        }
        return Math.min(at + 1, object.length());
    }

    private static int afterBlank(String text, int start) {
        int at = start;
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        return at;
    }

    /** The place of the colon that follows, or -1 if something else does. */
    private static int colonAfter(String object, int start) {
        int at = afterBlank(object, start);
        return at < object.length() && object.charAt(at) == ':' ? at : -1;
    }
}
