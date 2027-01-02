// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** Lists of texts written with their lengths; the written form is stored and digested, so it is pinned here. */
@VeridgerKind("UNIT")
class FramedTextTest {
    // TODO-CASE the written form of a list and of one item is the stored one, character for character
    @Test
    void theWrittenFormDoesNotChange() {
        assertEquals("0:", FramedText.encode(List.of()));
        assertEquals("4:4:ms,1;null;0:;2:\uD83D\uDE00;", FramedText.encode(Arrays.asList("ms,1", null, "", "\uD83D\uDE00")));
        assertNull(FramedText.encode(null));

        StringBuilder fields = new StringBuilder("x");
        FramedText.append(fields, "a;b");
        FramedText.append(fields, null);
        assertEquals("x3:a;b;null;", fields.toString());
    }

    // TODO-CASE a list keeps commas, colons, semicolons, line ends and absent items without loss
    @Test
    void aListIsReadBackWithoutLoss() {
        List<@Nullable String> special = Arrays.asList("ms,1", "ms;2:3", "ms\n4", null, "plain");
        assertEquals(special, FramedText.decode(Objects.requireNonNull(FramedText.encode(special))));
        assertEquals(List.of(), FramedText.decode(Objects.requireNonNull(FramedText.encode(List.of()))));
        assertThat(FramedText.decode("1:1:a;")).isUnmodifiable();
    }

    // TODO-CASE a damaged list is refused with what is wrong, and a huge item count takes no memory
    @Test
    void aDamagedListIsRefusedWithWhatIsWrong() {
        Map.of("ms1,ms2", "missing item count",
                "-1:a;", "invalid item count",
                "99999999999:", "item count out of range",
                "2:1:a;", "missing item length",
                "1:5:ab;", "truncated item",
                "1:2:abx", "missing item terminator",
                "1:2:ab;extra", "trailing content",
                "1:x:a;", "invalid item length",
                "2147483647:1:a;", "missing item length").forEach((damaged, what) -> assertEquals("Malformed encoded list: " + what,
                        assertThrows(IllegalStateException.class, () -> FramedText.decode(damaged)).getMessage(), damaged));
    }
}
