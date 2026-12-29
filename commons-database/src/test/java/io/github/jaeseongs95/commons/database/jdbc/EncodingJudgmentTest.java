// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** How the answers of the encoding probes are judged; the probe text is two Korean syllables and an emoji (three code points). */
class EncodingJudgmentTest {
    /** A count of UTF-16 units, a count of bytes, a lost emoji, and no text at all. */
    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {"4, 한글😀", "10, 한글😀", "3, 한글?", "3, NULL"})
    void anAnswerThatIsNotTheTextIsRefused(int characters, String value) {
        DatabaseException refused = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingProbe(characters, value), true));
        assertEquals(DatabaseFailure.DB_ENCODING_MISMATCH, refused.code());
    }

    @Test
    void theCountIsNotJudgedWhereTheProductDoesNotCountCodePointsButTheTextIs() {
        assertDoesNotThrow(() -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingProbe(3, "한글😀"), true));
        assertDoesNotThrow(() -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingProbe(4, "한글😀"), false));
        DatabaseException mismatch = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingProbe(4, "한글??"), false));
        assertEquals(DatabaseFailure.DB_ENCODING_MISMATCH, mismatch.code());
    }

    @Test
    void aCharacterSetThatIsNotUtf8mb4IsRefusedByItsNames() {
        DatabaseException refused = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.judgeCharacterSets(new DataSourceFactory.CharacterSets("utf8mb3", "utf8mb4", false)));
        assertEquals(DatabaseFailure.DB_ENCODING_MISMATCH, refused.code());
        assertTrue(refused.getMessage().contains("utf8mb3"), refused.getMessage());
        assertDoesNotThrow(() -> DataSourceFactory.judgeCharacterSets(new DataSourceFactory.CharacterSets("utf8mb4", "utf8mb4", true)));
    }
}
