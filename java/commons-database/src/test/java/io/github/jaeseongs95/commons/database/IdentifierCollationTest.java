// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What {@link IdentifierCollation#require} refuses from the two answers of the database. */
@VeridgerKind("UNIT")
class IdentifierCollationTest {
    private static final String DEFAULT_QUERY = DatabaseProduct.POSTGRESQL.dialect().inexactDefaultCollationQuery().orElseThrow();
    private static final String COLUMNS_QUERY = DatabaseProduct.POSTGRESQL.dialect().inexactColumnsQuery().orElseThrow();

    private final Connection connection = mock(Connection.class);
    private final Statement statement = mock(Statement.class);

    private void postgres(String defaultAnswer, String... columns) throws SQLException {
        DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(connection.createStatement()).thenReturn(statement);
        ResultSet first = mock(ResultSet.class);
        when(first.next()).thenReturn(true, false);
        when(first.getString(1)).thenReturn(defaultAnswer);
        when(statement.executeQuery(DEFAULT_QUERY)).thenReturn(first);
        ResultSet second = mock(ResultSet.class);
        Boolean[] more = new Boolean[columns.length];
        for (int at = 0; at < columns.length; at++) {
            more[at] = at + 1 < columns.length;
        }
        if (columns.length > 0) {
            when(second.next()).thenReturn(true, more);
            when(second.getString(1)).thenReturn(columns[0], java.util.Arrays.copyOfRange(columns, 1, columns.length));
        }
        when(statement.executeQuery(COLUMNS_QUERY)).thenReturn(second);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0266")
    void anInexactDefaultCollationIsRefusedBeforeTheColumnsAreAsked() throws SQLException {
        postgres("1");

        DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(connection));

        assertEquals(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, refused.code());
        verify(statement, never()).executeQuery(COLUMNS_QUERY);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0267")
    void nondeterministicColumnsAreAllNamed() throws SQLException {
        postgres("0", "a.name", "b.key");

        DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(connection));

        assertEquals(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, refused.code());
        assertTrue(refused.getMessage().endsWith("a.name, b.key"), refused.getMessage());
        postgres("0");
        assertEquals(IdentifierCollation.Answer.EXACT, IdentifierCollation.require(connection));
    }
}
