// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class UniqueCodesTest {
    private static final Pattern VALID = Pattern.compile("^[A-Z][A-Z0-9_]{0,31}$");

    // TODO-CASE a name keeps its own code when it is the only one and valid, and the others are numbered past the codes already taken
    @Test
    void namesGetCodesThatDiffer() {
        Map<String, String> codes = UniqueCodes.of(new TreeSet<>(List.of("api", "bug-fix", "bug fix", "123", "TAG_1", "x\uD83D\uDE00", "\u00DF")), VALID, "TAG_");

        assertEquals(Map.of(
                "123", "TAG_2",
                "TAG_1", "TAG_1",
                "api", "API",
                "bug fix", "TAG_3",
                "bug-fix", "TAG_4",
                "x\uD83D\uDE00", "X_",
                "\u00DF", "SS"), codes);
        assertThrows(UnsupportedOperationException.class, codes::clear);
        assertEquals(Map.of(), UniqueCodes.of(new TreeSet<>(), VALID, "TAG_"));
    }
}
