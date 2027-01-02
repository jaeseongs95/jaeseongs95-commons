// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.SqlParameterValue;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The value formats of {@link StoredValues}, with no database. */
@VeridgerKind("UNIT")
class StoredValuesTest {
    private enum Color {
        RED;

        @Override
        public String toString() {
            return "crimson";
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0016")
    void theParametersAreBoundAsTheColumnsHoldThem() {
        UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

        @Nullable Object[] bound = StoredValues.bind(Color.RED, Instant.parse("2026-03-04T05:06:07.089Z"), id, null, 7);

        SqlParameterValue name = (SqlParameterValue) java.util.Objects.requireNonNull(bound[0]);
        assertEquals(Types.VARCHAR, name.getSqlType());
        assertEquals("RED", name.getValue());
        assertArrayEquals(new @Nullable Object[] {LocalDateTime.of(2026, 3, 4, 5, 6, 7, 89_000_000), id.toString(), null, 7}, java.util.Arrays.copyOfRange(bound, 1, 5));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0814")
    void aTimeKeepsItsThreeDigitsOfMillisecondsAndNullStaysNull() {
        assertEquals("1970-01-01T00:00:00.000Z", StoredValues.iso(0));
        assertEquals(1_000, StoredValues.parseIso("1970-01-01T00:00:01.000Z"));
        assertEquals("1970-01-01T00:00:00.000Z", StoredValues.isoOrNull(StoredValues.ts(0L)));
        assertNull(StoredValues.ts((String) null));
        assertNull(StoredValues.instant(nullValue()));
        assertNull(StoredValues.isoOrNull((LocalDateTime) null));
        assertNull(StoredValues.isoOrNull((Instant) null));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0815")
    void aTextThatIsNoTimeIsRefused() {
        assertThrows(DateTimeParseException.class, () -> StoredValues.parseIso("yesterday"));
        assertThrows(DateTimeParseException.class, () -> StoredValues.ts("2026-03-04 05:06:07"));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }
}
