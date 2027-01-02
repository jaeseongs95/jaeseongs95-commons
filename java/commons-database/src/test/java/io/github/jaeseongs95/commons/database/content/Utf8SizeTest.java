// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** {@link Utf8Size} counts the bytes a text takes as UTF-8, not its characters. */
@VeridgerKind("UNIT")
class Utf8SizeTest {
    private record Row(@Utf8Size(max = 6) String text) {
    }

    private record NegativeLimit(@Utf8Size(max = -1) @Nullable String text) {
    }

    @AutoClose
    private final ValidatorFactory validation = Validation.buildDefaultValidatorFactory();

    /** A Hangul syllable takes three bytes and an emoji four (two characters of a Java string). */
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0816")
    @CsvSource({"'', true", "abcdef, true", "abcdefg, false", "가나, true", "가나다, false", "가나a, false", "😀ab, true", "😀abc, false", ", true"})
    void aTextIsMeasuredInBytes(String text, boolean accepted) {
        assertEquals(accepted, validation.getValidator().validate(new Row(text)).isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0817")
    void onePassCounterMatchesGetBytesLengthIncludingTwoByteAndUnpairedSurrogates() {
        List<String> samples = List.of(
                "", "a", "é", "ééé", "éééa", "가", "가나", "가나a",
                "\uD83D\uDE00", "\uD83D\uDE00ab", "\uD83D\uDE00abc",
                "\uD800", "\uDC00", "\uD800\uD800\uD800\uD800\uD800\uD800", "\uD800\uD800\uD800\uD800\uD800\uD800a",
                "\uD800a\uDC00\uD83D\uDE00");
        for (String sample : samples) {
            boolean expected = sample.getBytes(StandardCharsets.UTF_8).length <= 6;
            assertEquals(expected, validation.getValidator().validate(new Row(sample)).isEmpty(), "sample length=" + sample.length());
        }
        assertTrue(validation.getValidator().validate(new NegativeLimit(null)).isEmpty());
        assertFalse(validation.getValidator().validate(new NegativeLimit("")).isEmpty());
    }
}
