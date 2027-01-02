// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.util.Objects;

/**
 * Text for the files that register a program with a service manager: one word of a systemd command line and the text of an XML
 * element (a scheduled task of Windows, a property list of launchd). Both refuse the same characters: a control character, half
 * of a surrogate pair and the two code points that XML 1.0 excludes.
 */
public final class ServiceFileText {

    private ServiceFileText() {
    }

    /**
     * Returns the value as one quoted word of a systemd command line, with {@code \}, {@code "}, {@code %} and {@code $} escaped.
     *
     * @param value the word
     * @return the quoted word
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when the value holds a refused character; the message does not repeat the value
     */
    public static String systemdWord(String value) {
        requirePlain(value);
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("%", "%%").replace("$", "$$") + "\"";
    }

    /**
     * Returns the value as the text of an XML element.
     *
     * @param value the text
     * @return the escaped text
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when the value holds a refused character; the message does not repeat the value
     */
    public static String xmlText(String value) {
        requirePlain(value);
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static void requirePlain(String value) {
        Objects.requireNonNull(value, "value");
        if (value.codePoints().anyMatch(ServiceFileText::isRefused)) {
            throw new IllegalArgumentException(
                    "a value of a service file must not contain a control character or half of a surrogate pair");
        }
    }

    private static boolean isRefused(int character) {
        return Character.isISOControl(character) || Character.getType(character) == Character.SURROGATE
                || character == 0xFFFE || character == 0xFFFF;
    }
}
