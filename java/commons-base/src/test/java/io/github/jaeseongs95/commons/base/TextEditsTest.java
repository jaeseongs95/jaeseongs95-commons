// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.TextEdits.ByteEdit;
import io.github.jaeseongs95.commons.base.TextEdits.Edit;

/** Edits found in a decoded text and made in the bytes of its file. */
@VeridgerKind("UNIT")
class TextEditsTest {

    // TODO-CASE New lines take over the first line break of a text, and a line feed when it has none.
    @Test
    void theFirstLineBreakIsTheOneOfTheText() {
        assertEquals("\n", TextEdits.lineBreakOf("a\nb\r\n"));
        assertEquals("\r\n", TextEdits.lineBreakOf("a\r\nb\n"));
        assertEquals("\r", TextEdits.lineBreakOf("a\rb"));
        assertEquals("\n", TextEdits.lineBreakOf("ab"));
        assertEquals("\n", TextEdits.lineBreakOf(""));
    }

    // TODO-CASE Edits of characters become edits of UTF-8 bytes in the order of their places, and every byte outside them stays, byte order mark and line breaks included.
    @Test
    void editsOfATextAreEditsOfItsBytes() {
        String text = "\uFEFF\u00e9 = \uD83D\uDE00;\r\nb = 2;\r\n";
        int second = text.indexOf('2');
        int emoji = text.indexOf("\uD83D");

        List<ByteEdit> found = TextEdits.inBytes(text, List.of(new Edit(second, second + 1, "3"), new Edit(emoji, emoji + 2, "x"),
                new Edit(1, 1, "int "), new Edit(1, 1, "final ")));

        assertEquals(List.of(new ByteEdit(3, 3, "int "), new ByteEdit(3, 3, "final "), new ByteEdit(8, 12, "x"), new ByteEdit(19, 20, "3")), found);
        assertArrayEquals("\uFEFFint final \u00e9 = x;\r\nb = 3;\r\n".getBytes(StandardCharsets.UTF_8),
                TextEdits.apply(text.getBytes(StandardCharsets.UTF_8), found));
    }

    // TODO-CASE A removal that leaves its line blank takes the line break and the indentation of the next line, and one that leaves other text takes only its own characters.
    @Test
    void aRemovalLeavesNoEmptyLine() {
        String text = "  @A \r\n  @B\n  int x; @C\n@D";

        assertEquals("  @B\n  int x; @C\n@D", removed(text, "@A"));
        assertEquals("  @A \r\n  int x; @C\n@D", removed(text, "@B"));
        assertEquals("  @A \r\n  @B\n  int x; \n@D", removed(text, "@C"));
        assertEquals("  @A \r\n  @B\n  int x; @C\n", removed(text, "@D"));
    }

    private static String removed(String text, String part) {
        int start = text.indexOf(part);
        byte[] after = TextEdits.apply(text.getBytes(StandardCharsets.UTF_8), TextEdits.inBytes(text, List.of(new Edit(start, start + part.length(), ""))));
        return new String(after, StandardCharsets.UTF_8);
    }

    // TODO-CASE Edits that overlap, lie outside the text, end before they start or split a surrogate pair are refused.
    @Test
    void editsThatCannotBeMadeInATextAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> TextEdits.inBytes("abcd", List.of(new Edit(0, 2, "x"), new Edit(1, 3, "y"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.inBytes("abcd", List.of(new Edit(-1, 2, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.inBytes("abcd", List.of(new Edit(3, 2, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.inBytes("abcd", List.of(new Edit(4, 5, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.inBytes("\uD83D\uDE00", List.of(new Edit(1, 1, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.inBytes("\uD83D\uDE00", List.of(new Edit(0, 1, ""))));
    }

    // TODO-CASE Byte edits that lie outside the content, end before they start or come out of order are refused.
    @Test
    void editsThatCannotBeMadeInAContentAreRefused() {
        byte[] content = "abcd".getBytes(StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class, () -> TextEdits.apply(content, List.of(new ByteEdit(-1, 1, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.apply(content, List.of(new ByteEdit(2, 1, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.apply(content, List.of(new ByteEdit(4, 5, "x"))));
        assertThrows(IllegalArgumentException.class, () -> TextEdits.apply(content, List.of(new ByteEdit(2, 3, "x"), new ByteEdit(0, 1, "y"))));
    }
}
