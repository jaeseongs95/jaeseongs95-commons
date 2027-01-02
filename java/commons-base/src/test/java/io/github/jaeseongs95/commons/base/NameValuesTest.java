// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** A word of the command line gives a name and its values, or nothing. */
@VeridgerKind("UNIT")
class NameValuesTest {

    // TODO-CASE A word without an equals sign or without a name before it is refused.
    @ParameterizedTest
    @ValueSource(strings = {"", "name", "=value", "  =value"})
    void aWordWithoutANameIsRefused(String text) {
        assertEquals(Optional.empty(), NameValues.parse(text));
    }

    // TODO-CASE Values are split at commas and stripped, nothing after the equals sign gives none, and a later equals sign belongs to the value.
    @Test
    void theValuesAreSplitAndStripped() {
        assertEquals(Optional.of(new NameValues.Entry("kind", List.of("WEB", "API"))), NameValues.parse("kind=WEB, API"));
        assertEquals(Optional.of(new NameValues.Entry("note", List.of())), NameValues.parse("note="));
        assertEquals(Optional.of(new NameValues.Entry("a", List.of("b=c", "d"))), NameValues.parse(" a =b=c,, d ,"));
    }
}
