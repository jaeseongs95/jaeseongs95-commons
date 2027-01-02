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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.JDBCType;
import java.sql.NClob;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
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

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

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
    @VeridgerCase("CF-TC-UNIT-0830")
    void anEmptyTextBoundByNameByPositionOrInABatchIsStoredAsNull() {
        Object empty = "";
        client.sql("INSERT INTO note (id, body) VALUES (1, :body)").param("body", "").update();
        client.sql("INSERT INTO note (id, body) VALUES (2, ?)").param(empty).update();
        template.update("INSERT INTO note (id, body) VALUES (3, ?)", "");
        template.batchUpdate("INSERT INTO note (id, body) VALUES (?, ?)", List.of(new Object[] {4, ""}, new Object[] {5, "kept"}));

        assertEquals(List.of(1, 2, 3, 4), client.sql("SELECT id FROM note WHERE body IS NULL ORDER BY id").query(Integer.class).list());
        assertEquals("kept", client.sql("SELECT body FROM note WHERE id = 5").query(String.class).single());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0831")
    void aTextOfOneBlankIsAValueAndStaysOne() {
        Object space = " ";
        client.sql("INSERT INTO note (id, body) VALUES (1, ?)").param(space).update();

        assertEquals(" ", client.sql("SELECT body FROM note WHERE id = 1").query(String.class).single());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0832")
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
        when(clob.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());
        when(nclob.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());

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
    @VeridgerCase("CF-TC-UNIT-0833")
    void emptySetObjectPreservesExplicitTargetSqlTypeAndReaderIoErrorsThrowSqlException() throws SQLException, IOException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob clob = mock(Clob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(clob);
        when(clob.setCharacterStream(1L)).thenReturn(new StringWriter());

        EmptyTextAsNullDataSource ds = new EmptyTextAsNullDataSource(rawSource, true);
        try (Connection conn = ds.getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?,?)");
                Reader failingChunk = mock(Reader.class);
                Reader failingFirst = mock(Reader.class)) {
            ps.setObject(1, "", Types.CLOB);
            ps.setObject(2, "", JDBCType.NVARCHAR, 0);
            when(failingChunk.read()).thenReturn((int) 'a');
            when(failingChunk.read(any(char[].class), anyInt(), anyInt())).thenThrow(new IOException("stream broken"));
            assertThrows(SQLException.class, () -> ps.setClob(3, failingChunk));
            when(failingFirst.read()).thenThrow(new IOException("first read broken"));
            assertThrows(SQLException.class, () -> ps.setClob(4, failingFirst));
        }

        verify(rawStmt).setNull(1, Types.CLOB);
        verify(rawStmt).setNull(2, Types.NVARCHAR);
        verify(clob).free();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0834")
    void partialLengthReaderNegativeLengthReaderCallableStatementAndNonOracleEmptyReaderWorkConsistently() throws SQLException, IOException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        CallableStatement rawCall = mock(CallableStatement.class);
        Clob partialClob = mock(Clob.class);
        Clob callClob = mock(Clob.class);
        StringWriter partialWritten = new StringWriter();
        when(partialClob.setCharacterStream(1L)).thenReturn(partialWritten);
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
        assertEquals("abc", partialWritten.toString());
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
    @VeridgerCase("CF-TC-UNIT-0835")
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

    @Test
    @VeridgerCase("CF-TC-UNIT-0025")
    void callableNamedSettersAndNonMarkableReadersWorkSymmetricallyInBothModes() throws SQLException, IOException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        CallableStatement oracleCall = mock(CallableStatement.class);
        Clob c1 = mock(Clob.class);
        Clob c2 = mock(Clob.class);
        Clob c3 = mock(Clob.class);
        Clob c4 = mock(Clob.class);
        Clob c5 = mock(Clob.class);
        Clob c6 = mock(Clob.class);
        Clob c7 = mock(Clob.class);
        NClob nc1 = mock(NClob.class);
        NClob nc2 = mock(NClob.class);
        NClob nc3 = mock(NClob.class);
        NClob nc4 = mock(NClob.class);
        NClob nc5 = mock(NClob.class);
        NClob nc6 = mock(NClob.class);
        NClob nc7 = mock(NClob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareCall("{call oracle_named()}")).thenReturn(oracleCall);
        when(rawConnection.createClob()).thenReturn(c1, c2, c3, c4, c5, c6, c7);
        when(rawConnection.createNClob()).thenReturn(nc1, nc2, nc3, nc4, nc5, nc6, nc7);
        StringWriter c4Out = new StringWriter();
        StringWriter nc5Out = new StringWriter();
        StringWriter nc7Out = new StringWriter();
        when(c4.setCharacterStream(1L)).thenReturn(c4Out);
        when(c5.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());
        when(c6.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());
        when(c7.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());
        when(nc4.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());
        when(nc5.setCharacterStream(1L)).thenReturn(nc5Out);
        when(nc6.setCharacterStream(1L)).thenAnswer(_ -> new StringWriter());
        when(nc7.setCharacterStream(1L)).thenReturn(nc7Out);

        String overLimit = "w".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        Reader negNamed = new StringReader("ignored");
        EmptyTextAsNullDataSource oracleDs = new EmptyTextAsNullDataSource(rawSource, true);
        try (Connection conn = oracleDs.getConnection();
                CallableStatement cs = conn.prepareCall("{call oracle_named()}")) {
            cs.setString("p_empty_str", "");
            cs.setString("p_long_str", overLimit);
            cs.setNString("p_empty_nstr", "");
            cs.setNString("p_long_nstr", overLimit);
            cs.setObject("p_empty_obj", "");
            cs.setObject("p_long_obj", overLimit);
            cs.setObject("p_empty_obj_clob", "", Types.CLOB);
            cs.setObject("p_long_obj_vc", overLimit, Types.VARCHAR);
            cs.setObject("p_long_obj_nvc", overLimit, Types.NVARCHAR, 0);
            cs.setObject("p_empty_obj_jtype", "", JDBCType.NVARCHAR);
            cs.setObject("p_long_obj_nclob", overLimit, JDBCType.NCLOB, 0);
            cs.setCharacterStream("p_cs_empty", new StringReader(""));
            cs.setCharacterStream("p_cs_partial", new StringReader("abcdef"), 3);
            cs.setCharacterStream("p_cs_zero", new StringReader("ignored"), 0L);
            cs.setCharacterStream("p_cs_neg", negNamed, -1L);
            cs.setCharacterStream("p_cs_full", new StringReader("full"));
            cs.setNCharacterStream("p_ncs_full", new StringReader("nfull"));
            cs.setNCharacterStream("p_ncs_len", new StringReader("nlen123"), 4L);
            cs.setClob("p_clob_full", new StringReader("clob"));
            cs.setClob("p_clob_len", new StringReader("clob123"), 4L);
            cs.setNClob("p_nclob_full", new StringReader("nclob"));
            cs.setNClob("p_nclob_len", new StringReader("nclob123"), 5L);
        }

        verify(oracleCall).setNull("p_empty_str", Types.VARCHAR);
        verify(oracleCall).setClob("p_long_str", c1);
        verify(oracleCall).setNull("p_empty_nstr", Types.NVARCHAR);
        verify(oracleCall).setNClob("p_long_nstr", nc1);
        verify(oracleCall).setNull("p_empty_obj", Types.VARCHAR);
        verify(oracleCall).setClob("p_long_obj", c2);
        verify(oracleCall).setNull("p_empty_obj_clob", Types.CLOB);
        verify(oracleCall).setClob("p_long_obj_vc", c3);
        verify(oracleCall).setNClob("p_long_obj_nvc", nc2);
        verify(oracleCall).setNull("p_empty_obj_jtype", Types.NVARCHAR);
        verify(oracleCall).setNClob("p_long_obj_nclob", nc3);
        verify(oracleCall).setNull("p_cs_empty", Types.LONGVARCHAR);
        assertEquals("abc", c4Out.toString());
        verify(oracleCall).setClob("p_cs_partial", c4);
        verify(oracleCall).setNull("p_cs_zero", Types.LONGVARCHAR);
        verify(oracleCall).setCharacterStream("p_cs_neg", negNamed, -1L);
        verify(oracleCall).setClob("p_cs_full", c5);
        verify(oracleCall).setNClob("p_ncs_full", nc4);
        assertEquals("nlen", nc5Out.toString());
        verify(oracleCall).setNClob("p_ncs_len", nc5);
        verify(oracleCall).setClob("p_clob_full", c6);
        verify(oracleCall).setClob("p_clob_len", c7);
        verify(oracleCall).setNClob("p_nclob_full", nc6);
        assertEquals("nclob", nc7Out.toString());
        verify(oracleCall).setNClob("p_nclob_len", nc7);
        for (Clob clob : List.of(c1, c2, c3, c4, c5, c6, c7, nc1, nc2, nc3, nc4, nc5, nc6, nc7)) {
            verify(clob).free();
        }

        CallableStatement standardCall = mock(CallableStatement.class);
        PreparedStatement standardPs = mock(PreparedStatement.class);
        when(rawConnection.prepareCall("{call std_named()}")).thenReturn(standardCall);
        when(rawConnection.prepareStatement("INSERT INTO r VALUES (?,?,?,?,?)")).thenReturn(standardPs);

        Reader negInputStreamReader = new InputStreamReader(new ByteArrayInputStream("neg".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        EmptyTextAsNullDataSource standardDs = new EmptyTextAsNullDataSource(rawSource, false);
        try (Connection conn = standardDs.getConnection();
                CallableStatement cs = conn.prepareCall("{call std_named()}");
                PreparedStatement ps = conn.prepareStatement("INSERT INTO r VALUES (?,?,?,?,?)")) {
            cs.setString("n_str", "");
            cs.setNString("n_nstr", "");
            cs.setObject("n_obj", "", Types.CLOB);
            cs.setClob("n_clob_empty", new StringReader(""));
            cs.setNClob("n_nclob_empty", new StringReader(""));
            cs.setCharacterStream("n_cs_zero", new StringReader("abc"), 0);
            cs.setCharacterStream("n_cs_val", new StringReader("hello"), 5);
            cs.setNCharacterStream("n_ncs_val", new StringReader("test"), 4L);

            ps.setCharacterStream(1, new InputStreamReader(new ByteArrayInputStream("nonempty".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8), 0);
            ps.setCharacterStream(2, new InputStreamReader(new ByteArrayInputStream("x".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8), 1);
            ps.setCharacterStream(3, new InputStreamReader(new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8), 5);
            ps.setClob(4, new InputStreamReader(new ByteArrayInputStream(new byte[0]), StandardCharsets.UTF_8));
            ps.setCharacterStream(5, negInputStreamReader, -1L);
        }

        verify(standardCall).setNull("n_str", Types.VARCHAR);
        verify(standardCall).setNull("n_nstr", Types.NVARCHAR);
        verify(standardCall).setNull("n_obj", Types.CLOB);
        verify(standardCall).setNull("n_clob_empty", Types.CLOB);
        verify(standardCall).setNull("n_nclob_empty", Types.NCLOB);
        verify(standardCall).setNull("n_cs_zero", Types.LONGVARCHAR);
        ArgumentCaptor<Reader> namedReader = ArgumentCaptor.forClass(Reader.class);
        verify(standardCall).setCharacterStream(eq("n_cs_val"), namedReader.capture(), eq(5));
        assertEquals("hello", readToString(namedReader.getValue()));
        ArgumentCaptor<Reader> namedNReader = ArgumentCaptor.forClass(Reader.class);
        verify(standardCall).setNCharacterStream(eq("n_ncs_val"), namedNReader.capture(), eq(4L));
        assertEquals("test", readToString(namedNReader.getValue()));

        verify(standardPs).setNull(1, Types.LONGVARCHAR);
        ArgumentCaptor<Reader> oneCharReader = ArgumentCaptor.forClass(Reader.class);
        verify(standardPs).setCharacterStream(eq(2), oneCharReader.capture(), eq(1));
        assertEquals("x", readToString(oneCharReader.getValue()));
        ArgumentCaptor<Reader> multiCharReader = ArgumentCaptor.forClass(Reader.class);
        verify(standardPs).setCharacterStream(eq(3), multiCharReader.capture(), eq(5));
        assertEquals("hello", readToString(multiCharReader.getValue()));
        verify(standardPs).setNull(4, Types.CLOB);
        verify(standardPs).setCharacterStream(5, negInputStreamReader, -1L);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0836")
    void streamsReadersAcrossSurrogateBoundariesAndFreesClobOnFailure() throws SQLException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob surrogateClob = mock(Clob.class);
        Clob leadingSurrogateClob = mock(Clob.class);
        Clob ioFailClob = mock(Clob.class);
        Clob bindFailClob = mock(Clob.class);

        StringWriter surrogateOut = new StringWriter();
        StringWriter leadingOut = new StringWriter();
        when(surrogateClob.setCharacterStream(1L)).thenReturn(new Writer() {
            @Override
            public void write(char[] cbuf, int off, int len) {
                if (len > 0 && Character.isHighSurrogate(cbuf[off + len - 1])) {
                    throw new AssertionError("Dangling high surrogate at end of write chunk");
                }
                surrogateOut.write(cbuf, off, len);
            }

            @Override
            public void write(int c) {
                if (Character.isHighSurrogate((char) c)) {
                    throw new AssertionError("Dangling high surrogate written alone");
                }
                surrogateOut.write(c);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        when(leadingSurrogateClob.setCharacterStream(1L)).thenReturn(leadingOut);
        when(ioFailClob.setCharacterStream(1L)).thenReturn(new StringWriter());
        when(bindFailClob.setCharacterStream(1L)).thenReturn(new StringWriter());

        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(surrogateClob, leadingSurrogateClob, ioFailClob, bindFailClob);
        doThrow(new SQLException("bind boom")).when(rawStmt).setClob(4, bindFailClob);

        // Surrogate pair straddling the 8192-char read buffer boundary (first char read ahead + 8191 chars = 8192).
        String payload = "a".repeat(8192) + "😀" + "b".repeat(100);
        String leadingEmoji = "😀tail";
        try (var midFail = new Reader() {
            private boolean firstRead = true;

            @Override
            public int read(char[] cbuf, int off, int len) throws IOException {
                if (firstRead) {
                    firstRead = false;
                    cbuf[off] = 'x';
                    return 1;
                }
                throw new IOException("mid-stream failure");
            }

            @Override
            public void close() {
            }
        };
                Connection conn = new EmptyTextAsNullDataSource(rawSource, true).getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?,?)")) {
            ps.setClob(1, new StringReader(payload));
            ps.setClob(2, new StringReader(leadingEmoji), 6L);
            assertThrows(SQLException.class, () -> ps.setClob(3, midFail));
            assertThrows(SQLException.class, () -> ps.setClob(4, new StringReader("ok")));
        }

        assertEquals(payload, surrogateOut.toString());
        assertEquals(leadingEmoji, leadingOut.toString());
        verify(ioFailClob).free();
        verify(bindFailClob).free();
        verify(surrogateClob).free();
        verify(leadingSurrogateClob).free();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0837")
    void bindAsClobAndBindAsNClobFreeTemporaryObjectsAndPreserveSuppressedFailures() throws SQLException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob clobSetFail = mock(Clob.class);
        Clob clobBindFail = mock(Clob.class);
        java.sql.NClob nclobSetFail = mock(java.sql.NClob.class);
        java.sql.NClob nclobBindFail = mock(java.sql.NClob.class);

        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(clobSetFail, clobBindFail);
        when(rawConnection.createNClob()).thenReturn(nclobSetFail, nclobBindFail);

        String longText1 = "a".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        String longText2 = "b".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        String longText3 = "c".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);
        String longText4 = "d".repeat(EmptyTextAsNullDataSource.ORACLE_DIRECT_BIND_CHARACTERS + 1);

        doThrow(new SQLException("clob-set-fail")).when(clobSetFail).setString(1L, longText1);
        doThrow(new SQLException("clob-free-fail")).when(clobSetFail).free();
        doThrow(new SQLException("clob-bind-fail")).when(rawStmt).setClob(2, clobBindFail);
        doThrow(new SQLException("nclob-set-fail")).when(nclobSetFail).setString(1L, longText3);
        doThrow(new SQLException("nclob-free-fail")).when(nclobSetFail).free();
        doThrow(new SQLException("nclob-bind-fail")).when(rawStmt).setNClob(4, nclobBindFail);

        try (Connection conn = new EmptyTextAsNullDataSource(rawSource, true).getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?,?)")) {
            SQLException e1 = assertThrows(SQLException.class, () -> ps.setString(1, longText1));
            assertEquals("clob-set-fail", e1.getMessage());
            assertEquals(1, e1.getSuppressed().length);
            assertEquals("clob-free-fail", e1.getSuppressed()[0].getMessage());

            SQLException e2 = assertThrows(SQLException.class, () -> ps.setString(2, longText2));
            assertEquals("clob-bind-fail", e2.getMessage());

            SQLException e3 = assertThrows(SQLException.class, () -> ps.setNString(3, longText3));
            assertEquals("nclob-set-fail", e3.getMessage());
            assertEquals(1, e3.getSuppressed().length);
            assertEquals("nclob-free-fail", e3.getSuppressed()[0].getMessage());

            SQLException e4 = assertThrows(SQLException.class, () -> ps.setNString(4, longText4));
            assertEquals("nclob-bind-fail", e4.getMessage());
        }
        verify(clobSetFail).free();
        verify(clobBindFail).free();
        verify(nclobSetFail).free();
        verify(nclobBindFail).free();
    }

    private static String readToString(Reader reader) throws IOException {
        StringBuilder out = new StringBuilder();
        char[] buf = new char[32];
        int n;
        while ((n = reader.read(buf)) >= 0) {
            out.append(buf, 0, n);
        }
        return out.toString();
    }

    // TODO-CASE 선언한 길이보다 짧은 Reader는 저장하지 않고 SQLException
    @Test
    void aReaderShorterThanItsDeclaredLengthIsNotStored() throws SQLException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob clob = mock(Clob.class);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(clob);
        when(clob.setCharacterStream(1L)).thenReturn(new StringWriter());

        try (Connection conn = new EmptyTextAsNullDataSource(rawSource, true).getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?)")) {
            assertThrows(SQLException.class, () -> ps.setClob(1, new StringReader("abc"), 5L));
            assertThrows(SQLException.class, () -> ps.setCharacterStream(2, new StringReader(""), 1));
            assertThrows(SQLException.class, () -> ps.setObject(3, new StringReader(""), Types.CLOB, 1));
        }
        verify(clob).free();
        verify(rawStmt, never()).setClob(eq(1), any(Clob.class));

        try (Connection conn = new EmptyTextAsNullDataSource(rawSource, false).getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?)")) {
            assertThrows(SQLException.class, () -> ps.setCharacterStream(1, new StringReader(""), 1));
            ps.setCharacterStream(1, new StringReader("abc"), 5);
        }
        ArgumentCaptor<Reader> forwarded = ArgumentCaptor.forClass(Reader.class);
        verify(rawStmt).setCharacterStream(eq(1), forwarded.capture(), eq(5));
        // the driver reads the stream: it fails at the early end instead of giving a shorter text
        assertThrows(IOException.class, () -> readToString(forwarded.getValue()));
    }

    // TODO-CASE 문장의 getConnection은 감싼 연결
    @Test
    void theConnectionOfAStatementIsTheWrappedOne() throws SQLException {
        DataSource wrapped = new EmptyTextAsNullDataSource(database);
        try (Connection connection = wrapped.getConnection();
                PreparedStatement prepared = connection.prepareStatement("SELECT 1");
                Statement plain = connection.createStatement()) {
            assertSame(connection, prepared.getConnection());
            assertSame(connection, plain.getConnection());
        }
    }

    // TODO-CASE setObject에 준 Reader도 두 모드에서 빈 글은 NULL
    @Test
    void anEmptyReaderGivenToSetObjectIsNullInBothModes() throws SQLException {
        for (boolean oracle : new boolean[] {true, false}) {
            DataSource rawSource = mock(DataSource.class);
            Connection rawConnection = mock(Connection.class);
            PreparedStatement rawStmt = mock(PreparedStatement.class);
            when(rawSource.getConnection()).thenReturn(rawConnection);
            when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);

            try (Connection conn = new EmptyTextAsNullDataSource(rawSource, oracle).getConnection();
                    PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?,?,?)")) {
                ps.setObject(1, new StringReader(""));
                ps.setObject(2, new StringReader(""), Types.CLOB);
                ps.setObject(3, new StringReader("ignored"), JDBCType.NVARCHAR, 0);
            }

            verify(rawStmt).setNull(1, Types.LONGVARCHAR);
            verify(rawStmt).setNull(2, Types.CLOB);
            verify(rawStmt).setNull(3, Types.NVARCHAR);
        }
    }

    // TODO-CASE setObject에 준 글 Reader는 Oracle에서 Clob, 다른 곳에서 그대로
    @Test
    void aReaderGivenToSetObjectGoesAsAClobForOracleAndUnchangedElsewhere() throws SQLException, IOException {
        DataSource rawSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        PreparedStatement rawStmt = mock(PreparedStatement.class);
        Clob clob = mock(Clob.class);
        StringWriter written = new StringWriter();
        when(clob.setCharacterStream(1L)).thenReturn(written);
        when(rawSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.prepareStatement(anyString())).thenReturn(rawStmt);
        when(rawConnection.createClob()).thenReturn(clob);

        try (Connection conn = new EmptyTextAsNullDataSource(rawSource, true).getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?)")) {
            ps.setObject(1, new StringReader("text"));
        }
        assertEquals("text", written.toString());
        verify(rawStmt).setClob(1, clob);
        verify(clob).free();

        try (Connection conn = new EmptyTextAsNullDataSource(rawSource, false).getConnection();
                PreparedStatement ps = conn.prepareStatement("INSERT INTO t VALUES (?)")) {
            ps.setObject(1, new StringReader("other"), Types.VARCHAR);
        }
        ArgumentCaptor<Object> forwarded = ArgumentCaptor.forClass(Object.class);
        verify(rawStmt).setObject(eq(1), forwarded.capture(), eq(Types.VARCHAR));
        assertEquals("other", readToString((Reader) forwarded.getValue()));
    }
}
