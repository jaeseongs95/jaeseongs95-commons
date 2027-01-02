// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class TestNamesTest {

    /** U+3164 HANGUL FILLER, a letter that shows nothing. */
    private static final String HANGUL_FILLER = Character.toString(0x3164);
    /** U+00E9, the composed form of e with an acute accent. */
    private static final String COMPOSED_E_ACUTE = Character.toString(0x00E9);

    // TODO-CASE a name comes on one line without invisible edges or forbidden characters, and one that shows nothing is named as unnamed
    @Test
    void namesAreCleaned() {
        assertThat(TestNames.clean("  adds\r\nitem\t(1)\u200B ")).isEqualTo("adds item (1)");
        assertThat(TestNames.clean("e\u0301")).isEqualTo(COMPOSED_E_ACUTE);
        assertThat(TestNames.clean(null)).isEqualTo("(unnamed test)");
        assertThat(TestNames.clean(" " + HANGUL_FILLER + " ")).isEqualTo("(unnamed test)");
        assertThat(TestNames.isClean("adds item")).isTrue();
        assertThat(TestNames.isClean(" adds item")).isFalse();
    }

    // TODO-CASE a name longer than any index is kept whole
    @Test
    void aLongNameIsKeptWhole() {
        String name = "가".repeat(100_000);

        assertThat(TestNames.clean(name)).isEqualTo(name);
    }

    // TODO-CASE a label has the label characters and at most the length the caller allows
    @Test
    void labels() {
        assertThat(TestNames.isInvalidLabel("backend-1.unit_a", Integer.MAX_VALUE)).isFalse();
        assertThat(TestNames.isInvalidLabel("abc", 3)).isFalse();
        assertThat(TestNames.isInvalidLabel("abcd", 3)).isTrue();
        assertThat(TestNames.isInvalidLabel("", 3)).isTrue();
        assertThat(TestNames.isInvalidLabel("-x", 3)).isTrue();
        assertThat(TestNames.isInvalidLabel("a b", 10)).isTrue();
    }
}
