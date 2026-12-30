// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.sql.CallableStatement;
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
import org.mockito.ArgumentCaptor;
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
        try (Connection conn = ds.getConnection(); PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, atLimit);
            ps.setString(2, overLimit);
            ps.setNString(3, overLimit);
            ps.setObject(4, overLimit);
            ps.setObject(5, overLimit, Types.VARCHAR);
            ps.setObject(6, overLimit, Types.NVARCHAR);
            ps.setObject(7, overLimit, JDBCType.NCLOB);
            ps.setObject(8, overLimit, Types.OTHER);
            ps.setObject(9, new StringBuilder(overLimit), Types.CLOB, 0);
            ps.setObject(10, new StringBuilder(overLimit), JDBCType.NVARCHAR, 0);
            ps.setClob(11, new StringReader(atLimit), atLimit.length());
            ps.setNClob(12, new StringReader(overLimit));
            ps.setCharacterStream(13, new StringReader(overLimit), overLimit.length());
            ps.setNCharacterStream(14, new StringReader(overLimit), (long) overLimit.length());
            ps.setClob(15, new StringReader(""), 0L);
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
        verify(rawStmt).setClob(9, clob);
        verify(rawStmt).setNClob(10, nclob);
        verify(rawStmt).setClob(11, clob);
        verify(rawStmt).setNClob(12, nclob);
        verify(rawStmt).setClob(13, clob);
        verify(rawStmt).setNClob(14, nclob);
        verify(rawStmt).setNull(15, Types.CLOB);
    }

    @Test
    void emptySetObjectPreservesExplicitTargetSqlTypeAndReaderIoErrorsThrowSqlException() throws SQLException, IOException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);

        EmptyTextAsNullDataSource ds = new EmptyTextAsNullDataSource(rawSource, true);
        try (Connection conn = ds.getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?)");
                Reader failing = mock(Reader.class)) {
            ps.setObject(1, "", Types.CLOB);
            ps.setObject(2, "", JDBCType.NVARCHAR, 0);
            when(failing.read(any(char[].class), anyInt(), anyInt())).thenThrow(new IOException("stream broken"));
            assertThrows(SQLException.class, () -> ps.setClob(3, failing));
        }

        verify(rawStmt).setNull(1, Types.CLOB);
        verify(rawStmt).setNull(2, Types.NVARCHAR);
    }

    @Test
    void partialLengthReaderNegativeLengthReaderCallableStatementAndNonOracleEmptyReaderWorkConsistently() throws SQLException, IOException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        CallableStatement rawCall = mock(CallableStatement.class);
        Clob partialClob = mock(Clob.class);
        Clob callClob = mock(Clob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.prepareCall(anyString())).thenReturn(rawCall);
        when(rawConnection.createClob()).thenReturn(partialClob, callClob);

        EmptyTextAsNullDataSource oracleDs = new EmptyTextAsNullDataSource(rawSource, true);
        Reader negativeReader = new StringReader("ignored");
        String overLimit = "z".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        try (Connection conn = oracleDs.getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?, ?)");
                CallableStatement cs = conn.prepareCall("{call demo(?, ?)}")) {
            ps.setCharacterStream(1, new StringReader("abcdef"), 3);
            ps.setCharacterStream(2, negativeReader, -1L);
            cs.setString(1, "");
            cs.setString(2, overLimit);
        }
        verify(partialClob).setString(1, "abc");
        verify(rawStmt).setClob(1, partialClob);
        verify(rawStmt).setCharacterStream(2, negativeReader, -1L);
        verify(rawCall).setNull(1, Types.VARCHAR);
        verify(callClob).setString(1, overLimit);
        verify(rawCall).setClob(2, callClob);
        verify(partialClob).free();
        verify(callClob).free();

        PreparedStatement nonOracleStmt = mock(PreparedStatement.class);
        when(rawConnection.prepareStatement("INSERT INTO u VALUES (?, ?, ?)")).thenReturn(nonOracleStmt);
        EmptyTextAsNullDataSource standardDs = new EmptyTextAsNullDataSource(rawSource, false);
        try (Connection conn = standardDs.getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO u VALUES (?, ?, ?)")) {
            ps.setClob(1, new StringReader(""));
            ps.setCharacterStream(2, new StringReader("non-empty"), 0);
            ps.setCharacterStream(3, new StringReader("hello"), 5);
        }
        verify(nonOracleStmt).setNull(1, Types.CLOB);
        verify(nonOracleStmt).setNull(2, Types.LONGVARCHAR);
        ArgumentCaptor<Reader> readerCaptor = ArgumentCaptor.forClass(Reader.class);
        verify(nonOracleStmt).setCharacterStream(eq(3), readerCaptor.capture(), eq(5));
        char[] buf = new char[5];
        assertEquals(5, readerCaptor.getValue().read(buf));
        assertEquals("hello", new String(buf));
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
