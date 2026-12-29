// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Clob;
import java.sql.Connection;
import java.sql.JDBCType;
import java.sql.NClob;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** An empty text is stored as NULL, the one meaning of "no value", whichever way of Spring binds it. */
@VeridgerKind("UNIT")
class EmptyTextAsNullDataSourceTest {
    private final SingleConnectionDataSource database = new SingleConnectionDataSource("jdbc:h2:mem:" + UUID.randomUUID(), true);
    private final JdbcTemplate template = new JdbcTemplate(new EmptyTextAsNullDataSource(database));
    private final JdbcClient client = JdbcClient.create(template);

    @BeforeEach
    void createTheTable() {
        template.execute("CREATE TABLE note (id INTEGER PRIMARY KEY, body VARCHAR(20))");
    }

    @AfterEach
    void closeTheDatabase() {
        database.destroy();
    }

    @Test
    void anEmptyTextBoundByNameByPositionOrInABatchIsStoredAsNull() {
        client.sql("INSERT INTO note (id, body) VALUES (1, :body)").param("body", "").update();
        client.sql("INSERT INTO note (id, body) VALUES (2, ?)").param("").update();
        template.update("INSERT INTO note (id, body) VALUES (3, ?)", "");
        template.batchUpdate("INSERT INTO note (id, body) VALUES (?, ?)", List.of(new Object[] {4, ""}, new Object[] {5, "kept"}));

        assertEquals(List.of(1, 2, 3, 4), client.sql("SELECT id FROM note WHERE body IS NULL ORDER BY id").query(Integer.class).list());
        assertEquals("kept", client.sql("SELECT body FROM note WHERE id = 5").query(String.class).single());
    }

    @Test
    void aTextOfOneBlankIsAValueAndStaysOne() {
        client.sql("INSERT INTO note (id, body) VALUES (1, ?)").param(" ").update();

        assertEquals(" ", client.sql("SELECT body FROM note WHERE id = 1").query(String.class).single());
    }

    @Test
    void longTextBoundaryBindsDirectAt32766AndClobAt32767() throws SQLException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob clob = mock(Clob.class);
        NClob nclob = mock(NClob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(clob);
        when(rawConnection.createNClob()).thenReturn(nclob);

        String atLimit = "a".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS);
        String overLimit = "b".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);

        EmptyTextAsNullDataSource ds = new EmptyTextAsNullDataSource(rawSource, true);
        try (Connection conn = ds.getConnection(); PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?,?,?,?,?)")) {
            ps.setString(1, atLimit);
            ps.setString(2, overLimit);
            ps.setNString(3, overLimit);
            ps.setObject(4, overLimit);
            ps.setObject(5, overLimit, Types.VARCHAR);
            ps.setObject(6, overLimit, Types.NVARCHAR);
            ps.setObject(7, overLimit, JDBCType.NCLOB);
            ps.setObject(8, overLimit, Types.OTHER);
        }

        verify(rawStmt).setString(1, atLimit);
        verify(rawStmt, never()).setString(2, overLimit);
        verify(rawStmt).setClob(2, clob);
        verify(rawStmt).setNClob(3, nclob);
        verify(rawStmt).setClob(4, clob);
        verify(rawStmt).setClob(5, clob);
        verify(rawStmt).setNClob(6, nclob);
        verify(rawStmt).setNClob(7, nclob);
        verify(rawStmt).setObject(8, overLimit, Types.OTHER);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0015")
    void closeFreesAllClobsAndChainsSuppressedExceptions() throws SQLException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob first = mock(Clob.class);
        Clob second = mock(Clob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(first, second);

        SQLException closeError = new SQLException("close failed");
        SQLException firstFreeError = new SQLException("first free failed");
        SQLException secondFreeError = new SQLException("second free failed");
        doThrow(closeError).when(rawStmt).close();
        doThrow(firstFreeError).when(first).free();
        doThrow(secondFreeError).when(second).free();

        String overLimit = "x".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        EmptyTextAsNullDataSource ds = new EmptyTextAsNullDataSource(rawSource, true);
        Connection conn = ds.getConnection();
        PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?, ?)");
        ps.setString(1, overLimit);
        ps.setString(2, overLimit);

        SQLException thrown = assertThrows(SQLException.class, ps::close);
        assertSame(closeError, thrown);
        assertEquals(2, thrown.getSuppressed().length);
        assertSame(firstFreeError, thrown.getSuppressed()[0]);
        assertSame(secondFreeError, thrown.getSuppressed()[1]);
        verify(first).free();
        verify(second).free();
        verify(rawStmt, never()).setString(anyInt(), anyString());
    }

    @Test
    void closeReportsFirstFreeFailureAndStillFreesRemainingClobs() throws SQLException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob first = mock(Clob.class);
        Clob second = mock(Clob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(first, second);

        SQLException firstFreeError = new SQLException("first free failed");
        doThrow(firstFreeError).when(first).free();

        String overLimit = "y".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        EmptyTextAsNullDataSource ds = new EmptyTextAsNullDataSource(rawSource, true);
        Connection conn = ds.getConnection();
        PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?, ?)");
        ps.setString(1, overLimit);
        ps.setString(2, overLimit);

        SQLException thrown = assertThrows(SQLException.class, ps::close);
        assertSame(firstFreeError, thrown);
        assertEquals(0, thrown.getSuppressed().length);
        verify(first).free();
        verify(second).free();
    }
}
