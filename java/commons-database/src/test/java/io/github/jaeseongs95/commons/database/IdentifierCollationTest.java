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
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What {@link IdentifierCollation#require} refuses from the two answers of the database. */
@VeridgerKind("UNIT")
class IdentifierCollationTest {
    private static final String DEFAULT_QUERY = DatabaseProduct.POSTGRESQL.dialect().inexactDefaultCollationQuery().orElseThrow();
    private static final String COLUMNS_QUERY = DatabaseProduct.POSTGRESQL.dialect().inexactColumnsQuery().orElseThrow();

    private final Connection connection = mock(Connection.class);
    private final Statement statement = mock(Statement.class);

    private DataSource database() throws SQLException {
        DataSource database = mock(DataSource.class);
        when(database.getConnection()).thenReturn(connection);
        return database;
    }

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

        DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(database()));

        assertEquals(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, refused.code());
        verify(statement, never()).executeQuery(COLUMNS_QUERY);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0267")
    void nondeterministicColumnsAreAllNamed() throws SQLException {
        postgres("0", "a.name", "b.key");

        DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(database()));

        assertEquals(DatabaseFailure.DATABASE_COLLATION_INSENSITIVE, refused.code());
        assertTrue(refused.getMessage().endsWith("a.name, b.key"), refused.getMessage());
        assertEquals(List.of("a.name", "b.key"), refused.details().get("columns"));
        postgres("0");
        assertEquals(IdentifierCollation.Answer.EXACT, IdentifierCollation.require(database()));
    }

    // TODO-CASE inspect는 던지지 않고 기본 정렬과 열 목록을 따로 알림
    @Test
    void inspectTellsTheDefaultAndTheColumnsApartWithoutRefusing() throws SQLException {
        postgres("1");
        assertEquals(new IdentifierCollation.Findings(IdentifierCollation.Answer.INEXACT, true, List.of()), IdentifierCollation.inspect(connection));
        postgres("0", "a.name");
        assertEquals(new IdentifierCollation.Findings(IdentifierCollation.Answer.INEXACT, false, List.of("a.name")), IdentifierCollation.inspect(connection));
        postgres("0");
        assertEquals(new IdentifierCollation.Findings(IdentifierCollation.Answer.EXACT, false, List.of()), IdentifierCollation.inspect(connection));
    }

    // TODO-CASE 기본 정렬이 틀리면 거절 세부에 열 목록이 없음
    @Test
    void aRefusedDefaultCollationNamesNoColumn() throws SQLException {
        postgres("1");

        DatabaseException refused = assertThrows(DatabaseException.class, () -> IdentifierCollation.require(database()));

        assertTrue(refused.details().isEmpty(), refused.details().toString());
    }

    // TODO-CASE 모든 제품의 방언이 식별자 콜레이션을 묻는 조회를 가짐
    @ParameterizedTest
    @EnumSource(DatabaseProduct.class)
    void everyProductIsAsked(DatabaseProduct product) {
        assertTrue(product.dialect().inexactDefaultCollationQuery().isPresent() && product.dialect().inexactColumnsQuery().isPresent(), product.name());
    }

    // TODO-CASE H2의 IGNORECASE와 정렬 설정은 거절하고 IGNORECASE 열은 이름을 알림
    @Test
    void h2IsCheckedForItsCaseSettings() throws SQLException {
        try (Connection exact = new org.h2.Driver().connect("jdbc:h2:mem:collation_exact", new java.util.Properties());
                Connection folded = new org.h2.Driver().connect("jdbc:h2:mem:collation_folded", new java.util.Properties());
                Statement plain = exact.createStatement(); Statement ignoring = folded.createStatement()) {
            plain.execute("CREATE TABLE account (name VARCHAR_IGNORECASE(32))");
            ignoring.execute("SET COLLATION ENGLISH STRENGTH PRIMARY");

            assertEquals(new IdentifierCollation.Findings(IdentifierCollation.Answer.INEXACT, false, List.of("ACCOUNT.NAME")), IdentifierCollation.inspect(exact));
            assertEquals(new IdentifierCollation.Findings(IdentifierCollation.Answer.INEXACT, true, List.of()), IdentifierCollation.inspect(folded));
        }
    }
}
