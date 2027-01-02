// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** The one rule of the message of a result: masked, made storable and kept whole. */
@VeridgerKind("UNIT")
class ResultMessageTest {

    private static final UnaryOperator<String> MASK = text -> text.replaceAll("TOKEN-\\d+", "[id]");

    // TODO-CASE a message is kept whole, however long it is, with the mask applied and its edges stripped
    @Test
    void theWholeMessageIsKept() {
        assertThat(ResultMessage.of(null, MASK)).isNull();
        assertThat(ResultMessage.of(" \n ", MASK)).isNull();
        assertThat(ResultMessage.of("  see TOKEN-1  ", MASK)).isEqualTo("see [id]");

        String faces = "\uD83D\uDE00".repeat(5_000);
        assertThat(ResultMessage.of(faces + "x", MASK)).isEqualTo(faces + "x");

        String lines = "x".repeat(100_000) + "\n\tat TOKEN-1 and more";
        assertThat(ResultMessage.of(lines, MASK)).isEqualTo("x".repeat(100_000) + "\n\tat [id] and more");
    }

    // TODO-CASE a character that no text store holds is replaced before the mask and the rest of the message is kept
    @Test
    void unstorableCharactersAreReplaced() {
        assertThat(ResultMessage.of("a\u0000b\uD800c\uDC00d", MASK)).isEqualTo("a\uFFFDb\uFFFDc\uFFFDd");
    }
}
