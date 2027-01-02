// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.UncategorizedSQLException;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseProduct;

/** How the answers of the encoding probes are judged; the probe text is two Korean syllables and an emoji (three code points). */
class EncodingJudgmentTest {
    /** A count of UTF-16 units, a count of bytes, a lost emoji, and no text at all. */
    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {"4, 한글😀", "10, 한글😀", "3, 한글?", "3, NULL"})
    void anAnswerThatIsNotTheTextIsRefused(int characters, String value) {
        DatabaseException refused = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingAnswer(characters, value), true));
        assertEquals(DatabaseFailure.DB_ENCODING_MISMATCH, refused.code());
    }

    @Test
    void theCountIsNotJudgedWhereTheProductDoesNotCountCodePointsButTheTextIs() {
        assertDoesNotThrow(() -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingAnswer(3, "한글😀"), true));
        assertDoesNotThrow(() -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingAnswer(4, "한글😀"), false));
        DatabaseException mismatch = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingAnswer(4, "한글??"), false));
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

    private static boolean refused(Throwable failure) {
        return DataSourceFactory.refusesText(failure, DatabaseProduct.POSTGRESQL.dialect());
    }

    private static RuntimeException failedWith(SQLException cause) {
        return new UncategorizedSQLException("StatementCallback", "SELECT 1", cause);
    }

    // TODO-CASE a probe failing with SQLSTATE class 22 is an encoding refusal
    @ParameterizedTest
    @ValueSource(strings = {"22P05", "22021", "22000", "22"})
    void aDataExceptionIsAnEncodingRefusal(String state) {
        assertTrue(refused(failedWith(new SQLException("no equivalent", state))));
    }

    // TODO-CASE a probe failing for another reason is not an encoding refusal
    @ParameterizedTest
    @ValueSource(strings = {"08006", "08001", "42601", "23505", "57014", "2", "HY000", ""})
    void anotherFailureIsNotAnEncodingRefusal(String state) {
        assertFalse(refused(failedWith(new SQLException("some failure", state))));
    }

    // TODO-CASE the first SQLSTATE of the first SQLException and its next exceptions decides
    @Test
    void theFirstStateOfTheFirstSqlExceptionDecides() {
        assertFalse(refused(failedWith(new SQLException("no state"))));
        assertFalse(refused(new IllegalStateException("not a database failure")));
        assertTrue(refused(new IllegalStateException("outer", new RuntimeException("middle", new SQLException("inner", "22021")))));

        SQLException noState = new SQLException("no state");
        noState.setNextException(new SQLException("second", "22P05"));
        assertTrue(refused(failedWith(noState)));

        SQLException connection = new SQLException("first", "08006");
        connection.setNextException(new SQLException("second", "22P05"));
        assertFalse(refused(failedWith(connection)));

        // The cause of an SQLException is not a next exception: the HY000 decides.
        assertFalse(refused(new IllegalStateException(new SQLException("batch", "HY000", new SQLException("cause", "22021")))));
    }

    // TODO-CASE the walk over next exceptions and causes ends on a loop
    @Test
    void theWalkEndsOnALoop() {
        SQLException first = new SQLException("a");
        SQLException second = new SQLException("b");
        first.setNextException(second);
        second.setNextException(first);
        assertFalse(refused(failedWith(first)));

        RuntimeException a = new RuntimeException("a");
        RuntimeException b = new RuntimeException("b", a);
        a.initCause(b);
        assertFalse(refused(new IllegalStateException("outer", a)));
    }
}
