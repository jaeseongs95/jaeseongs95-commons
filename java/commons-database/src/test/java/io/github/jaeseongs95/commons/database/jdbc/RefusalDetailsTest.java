// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** A refused start-up check carries the values its message names, so that an application can word the refusal itself. */
@VeridgerKind("UNIT")
class RefusalDetailsTest {
    private static DataSource postgres(int major, String version) throws SQLException {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(metadata.getDatabaseMajorVersion()).thenReturn(major);
        when(metadata.getDatabaseProductVersion()).thenReturn(version);
        return source;
    }

    // TODO-CASE 제품과 판 거절 세부
    @Test
    void anotherProductAndAnOldServerNameBothSides() throws SQLException {
        DataSource source = postgres(1, "1.0 (test build)");

        DatabaseException other = assertThrows(DatabaseException.class, () -> DataSourceFactory.requireProduct(source, "jdbc:mariadb://127.0.0.1/app", 0));
        assertEquals(DatabaseFailure.DATABASE_PRODUCT_MISMATCH, other.code());
        assertEquals(Map.of("expected", "MARIADB", "actual", "PostgreSQL"), other.details());

        DatabaseException old = assertThrows(DatabaseException.class, () -> DataSourceFactory.requireProduct(source, "jdbc:postgresql://127.0.0.1/app", 999));
        assertEquals(DatabaseFailure.DB_VERSION_TOO_OLD, old.code());
        assertEquals(Map.of("actual", "1.0 (test build)", "minimum", "999"), old.details());
    }

    // TODO-CASE 인코딩 거절 세부
    @Test
    void anEncodingRefusalNamesWhatTheDatabaseAnswered() {
        DatabaseException text = assertThrows(DatabaseException.class, () -> DataSourceFactory.judgeEncoding(new DataSourceFactory.EncodingAnswer(3, "??"), false));
        assertEquals(Map.of("characters", 3, "value", "??"), text.details());

        DatabaseException sets = assertThrows(DatabaseException.class,
                () -> DataSourceFactory.judgeCharacterSets(new DataSourceFactory.CharacterSets("utf8mb3", "utf8mb4", false)));
        assertEquals(Map.of("schemaSet", "utf8mb3", "serverSet", "utf8mb4"), sets.details());
    }
}
