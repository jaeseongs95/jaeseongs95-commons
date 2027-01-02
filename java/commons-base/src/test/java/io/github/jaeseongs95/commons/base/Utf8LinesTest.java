// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The lines of a UTF-8 text, each bounded and read strictly. */
@VeridgerKind("UNIT")
class Utf8LinesTest {
    private static Utf8Lines of(String text, int max) {
        return new Utf8Lines(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), max);
    }

    // TODO-CASE lines are read in turn with their numbers, without line ends and the byte order mark of the first
    @Test
    void linesAreReadInTurn() throws IOException {
        Utf8Lines lines = of("\uFEFFone\r\n\n\uFEFFthree\nlast", 16);
        assertEquals(0, lines.number());
        assertEquals("one", lines.next());
        assertEquals("", lines.next());
        assertEquals("\uFEFFthree", lines.next());
        assertEquals("last", lines.next());
        assertEquals(4, lines.number());
        assertNull(lines.next());
        assertNull(lines.next());
        assertEquals(4, lines.number());
    }

    // TODO-CASE a line above the limit is refused with its number and not shortened
    @Test
    void aLineAboveTheLimitIsRefused() throws IOException {
        Utf8Lines lines = of("abcd\r\nabcde\n", 4);
        assertEquals("abcd", lines.next());
        Utf8Lines.LineRefusedException refused = assertThrows(Utf8Lines.LineRefusedException.class, lines::next);
        assertEquals(Utf8Lines.Reason.TOO_LONG, refused.reason());
        assertEquals(2, refused.line());
    }

    // TODO-CASE a line that is no UTF-8 is refused with its number and not repaired
    @Test
    void aLineThatIsNoUtf8IsRefused() throws IOException {
        Utf8Lines lines = new Utf8Lines(new ByteArrayInputStream(new byte[] {'a', '\n', (byte) 0xC3, '(', '\n'}), 16);
        assertEquals("a", lines.next());
        Utf8Lines.LineRefusedException refused = assertThrows(Utf8Lines.LineRefusedException.class, lines::next);
        assertEquals(Utf8Lines.Reason.BAD_ENCODING, refused.reason());
        assertEquals(2, refused.line());
    }
}
