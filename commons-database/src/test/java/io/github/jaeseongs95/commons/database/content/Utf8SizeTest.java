// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@link Utf8Size} counts the bytes a text takes as UTF-8, not its characters. */
class Utf8SizeTest {
    private record Row(@Utf8Size(max = 6) String text) {
    }

    @AutoClose
    private final ValidatorFactory validation = Validation.buildDefaultValidatorFactory();

    /** A Hangul syllable takes three bytes and an emoji four (two characters of a Java string). */
    @ParameterizedTest
    @CsvSource({"'', true", "abcdef, true", "abcdefg, false", "가나, true", "가나다, false", "가나a, false", "😀ab, true", "😀abc, false", ", true"})
    void aTextIsMeasuredInBytes(String text, boolean accepted) {
        assertEquals(accepted, validation.getValidator().validate(new Row(text)).isEmpty());
    }
}
