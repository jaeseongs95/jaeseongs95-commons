// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.SecureRandom;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.SqlParameterValue;

/** The value formats of {@link StoredValues}, with no database. */
class StoredValuesTest {
    private enum Color { RED }

    @Test
    void theParametersAreBoundAsTheColumnsHoldThem() {
        UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

        Object[] bound = StoredValues.bind(Color.RED, Instant.parse("2026-03-04T05:06:07.089Z"), id, null, 7);

        SqlParameterValue name = (SqlParameterValue) bound[0];
        assertEquals(Types.VARCHAR, name.getSqlType());
        assertEquals(Color.RED, name.getValue());
        assertArrayEquals(new Object[] {LocalDateTime.of(2026, 3, 4, 5, 6, 7, 89_000_000), id.toString(), null, 7}, java.util.Arrays.copyOfRange(bound, 1, 5));
    }

    @Test
    void aTimeKeepsItsThreeDigitsOfMillisecondsAndNullStaysNull() {
        assertEquals("1970-01-01T00:00:00.000Z", StoredValues.iso(0));
        assertEquals(1_000, StoredValues.parseIso("1970-01-01T00:00:01.000Z"));
        assertEquals("1970-01-01T00:00:00.000Z", StoredValues.isoOrNull(StoredValues.ts(0L)));
        assertNull(StoredValues.ts((String) null));
        assertNull(StoredValues.instant(null));
        assertNull(StoredValues.isoOrNull((LocalDateTime) null));
        assertNull(StoredValues.isoOrNull((Instant) null));
    }

    @Test
    void aTextThatIsNoTimeIsRefused() {
        assertThrows(DateTimeParseException.class, () -> StoredValues.parseIso("yesterday"));
        assertThrows(DateTimeParseException.class, () -> StoredValues.ts("2026-03-04 05:06:07"));
    }

    @Test
    void randomTextsAreAsLongAsTheirBytes() {
        SecureRandom random = new SecureRandom();
        assertEquals(32, StoredValues.randomHex(random, 16).length());
        assertEquals(22, StoredValues.randomBase64Url(random, 16).length());
    }
}
