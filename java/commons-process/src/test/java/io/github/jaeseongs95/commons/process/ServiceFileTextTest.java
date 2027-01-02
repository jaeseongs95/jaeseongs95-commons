// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The text of the files that register a program with a service manager. */
@VeridgerKind("UNIT")
class ServiceFileTextTest {

    // TODO-CASE A systemd word is quoted, and what systemd would expand or end the word at is escaped.
    @Test
    void escapesASystemdWord() {
        assertEquals("\"/opt/a\\\\b\\\"c%%d$$e/java\"", ServiceFileText.systemdWord("/opt/a\\b\"c%d$e/java"));
    }

    // TODO-CASE The characters that XML reads as markup are escaped, and a character of two units stays whole.
    @Test
    void escapesXmlText() {
        assertEquals("a&amp;b&lt;c&gt;d&quot;e&apos;f&amp;amp;\uD83D\uDE00", ServiceFileText.xmlText("a&b<c>d\"e'f&amp;\uD83D\uDE00"));
    }

    // TODO-CASE Both kinds of service file refuse the same characters without repeating the value.
    @ParameterizedTest
    @ValueSource(ints = {0x00, 0x01, '\t', '\n', '\r', 0x1F, 0x7F, 0x85, 0x9F, 0xD800, 0xDFFF, 0xFFFE, 0xFFFF})
    void bothRefuseTheSameCharacters(int character) {
        String value = "before" + (char) character + "after";
        String message = "a value of a service file must not contain a control character or half of a surrogate pair";

        assertEquals(message, assertThrows(IllegalArgumentException.class, () -> ServiceFileText.systemdWord(value)).getMessage());
        assertEquals(message, assertThrows(IllegalArgumentException.class, () -> ServiceFileText.xmlText(value)).getMessage());
    }
}
