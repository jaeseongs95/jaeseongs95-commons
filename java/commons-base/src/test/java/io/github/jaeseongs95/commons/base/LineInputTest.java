// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** One line is read and no further, its limit counts the text only, and what held it is cleared. */
@VeridgerKind("UNIT")
class LineInputTest {
    /** U+FEC0: its first byte in UTF-8 is that of the byte order mark, and it goes on differently. */
    private static final String SAME_FIRST_BYTE_AS_THE_MARK = Character.toString(0xFEC0);

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static @Nullable String line(String text, int maxBytes, LineInput.Bom bom) throws IOException {
        byte[] line = LineInput.readLine(stream(text), maxBytes, bom);
        return line == null ? null : new String(line, StandardCharsets.UTF_8);
    }

    // TODO-CASE A line of the limit is read with either line end or none, and one byte more is refused without any of it in the message.
    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "", "\r"})
    void theLimitCountsTheTextAndNotTheLineEnd(String end) throws IOException {
        String longest = "x".repeat(1024);
        assertEquals(longest, line(longest + end, 1024, LineInput.Bom.KEEP));

        LineInput.LineTooLongException refused = assertThrows(LineInput.LineTooLongException.class, () -> line(longest + "y" + end, 1024, LineInput.Bom.KEEP));
        assertFalse(refused.getMessage().contains("xxx"));
    }

    // TODO-CASE A CR above the limit that does not end the line is refused with the line.
    @Test
    void aCarriageReturnWithinALineCounts() {
        assertThrows(LineInput.LineTooLongException.class, () -> line("abc\rd\n", 3, LineInput.Bom.KEEP));
        assertThrows(LineInput.LineTooLongException.class, () -> line("abc\r\r\n", 3, LineInput.Bom.KEEP));
    }

    // TODO-CASE Reading one line leaves the next lines in the stream, and the end of the stream is null where an empty line is empty.
    @Test
    void onlyOneLineIsConsumed() throws IOException {
        InputStream in = stream("first\r\n\nthird");
        assertArrayEquals("first".getBytes(StandardCharsets.UTF_8), LineInput.readLine(in, 16, LineInput.Bom.KEEP));
        assertEquals("\nthird".length(), in.available());
        assertArrayEquals(new byte[0], LineInput.readLine(in, 16, LineInput.Bom.KEEP));
        assertArrayEquals("third".getBytes(StandardCharsets.UTF_8), LineInput.readLine(in, 16, LineInput.Bom.KEEP));
        assertNull(LineInput.readLine(in, 16, LineInput.Bom.KEEP));
    }

    // TODO-CASE A byte order mark is kept and counted, or skipped and not counted, as the caller says; the start of one that does not go on stays text.
    @Test
    void theByteOrderMarkIsAsTheCallerSays() throws IOException {
        assertEquals("\uFEFFab", line("\uFEFFab\n", 5, LineInput.Bom.KEEP));
        assertThrows(LineInput.LineTooLongException.class, () -> line("\uFEFFab\n", 4, LineInput.Bom.KEEP));
        assertEquals("ab", line("\uFEFFab\n", 2, LineInput.Bom.SKIP));
        assertEquals("", line("\uFEFF", 0, LineInput.Bom.SKIP));
        assertEquals(SAME_FIRST_BYTE_AS_THE_MARK, line(SAME_FIRST_BYTE_AS_THE_MARK + "\n", 3, LineInput.Bom.SKIP));
        assertThrows(LineInput.LineTooLongException.class, () -> line(SAME_FIRST_BYTE_AS_THE_MARK + "\n", 2, LineInput.Bom.SKIP));
    }

    // TODO-CASE A line longer than the first buffer arrives whole, and a limit out of range is refused before anything is read.
    @Test
    void longLinesGrowAndTheLimitIsChecked() throws IOException {
        String text = "0123456789".repeat(100);
        assertEquals(text, line(text + "\n", Integer.MAX_VALUE - 9, LineInput.Bom.KEEP));
        try (InputStream in = stream("a\n")) {
            assertThrows(IllegalArgumentException.class, () -> LineInput.readLine(in, -1, LineInput.Bom.KEEP));
            assertThrows(IllegalArgumentException.class, () -> LineInput.readLine(in, Integer.MAX_VALUE - 8, LineInput.Bom.KEEP));
            assertEquals(2, in.available());
        }
    }

    // TODO-CASE The characters of a line are strict UTF-8, a cut character is refused, and the bytes given are cleared either way.
    @Test
    void theCharactersAreStrictUtf8AndTheBytesAreCleared() throws CharacterCodingException {
        byte[] good = "päss 한글 😀".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals("päss 한글 😀".toCharArray(), LineInput.utf8(good));
        assertArrayEquals(new byte[good.length], good);

        byte[] cut = {'a', (byte) 0xED, (byte) 0x95};
        assertThrows(CharacterCodingException.class, () -> LineInput.utf8(cut));
        assertArrayEquals(new byte[3], cut);
    }
}
