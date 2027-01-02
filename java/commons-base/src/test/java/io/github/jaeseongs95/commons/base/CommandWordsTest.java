// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Which words of a command line can be options and which are operands. */
@VeridgerKind("UNIT")
class CommandWordsTest {

    // TODO-CASE Without an end of options every word can be an option and the words without the dashes are operands.
    @Test
    void withoutAnEndOfOptions() {
        assertEquals(List.of("run", "--x", "file"), CommandWords.beforeEndOfOptions("run", "--x", "file"));
        assertEquals(List.of("run", "file"), CommandWords.operands("run", "--x", "file"));
        assertEquals(List.of(), CommandWords.operands());
    }

    // TODO-CASE The end of options splits the words, and every word after it is an operand whatever it looks like.
    @Test
    void theEndOfOptionsSplitsTheWords() {
        String[] words = {"--x", "run", "--", "--x", "--", "file"};

        assertEquals(List.of("--x", "run"), CommandWords.beforeEndOfOptions(words));
        assertEquals(List.of("run", "--x", "--", "file"), CommandWords.operands(words));
    }

    // TODO-CASE An end of options that is the first or the last word leaves nothing on that side.
    @Test
    void theEndOfOptionsFirstOrLast() {
        assertEquals(List.of(), CommandWords.beforeEndOfOptions("--", "--x"));
        assertEquals(List.of("--x"), CommandWords.operands("--", "--x"));
        assertEquals(List.of("run"), CommandWords.beforeEndOfOptions("run", "--"));
        assertEquals(List.of("run"), CommandWords.operands("run", "--"));
    }
}
