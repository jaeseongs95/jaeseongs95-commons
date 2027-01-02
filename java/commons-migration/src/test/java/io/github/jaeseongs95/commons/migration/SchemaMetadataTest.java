// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.mysql.MySqlDdl;
import io.github.jaeseongs95.commons.database.postgres.PostgresDdl;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a driver's metadata says about the schema of the scripts, on H2: it stores an unquoted name in upper case. */
@VeridgerKind("MIG")
class SchemaMetadataTest {
    /** Digits that a reader takes for ASCII digits, so they are given by their code points. */
    private static final String ARABIC_INDIC_DIGITS = Character.toString(0x0660) + Character.toString(0x0661);
    private static final String FULLWIDTH_DIGITS = Character.toString(0xFF10) + Character.toString(0xFF11);
    private EmbeddedDatabase database;
    private Connection connection;

    @BeforeEach
    void open() throws SQLException {
        database = new EmbeddedDatabaseBuilder().setType(EmbeddedDatabaseType.H2).generateUniqueName(true).build();
        connection = database.getConnection();
    }

    @AfterEach
    void close() throws SQLException {
        connection.close();
        database.shutdown();
    }

    private void run(String... statements) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    @Test
    void aSchemaIsThereOnceItIsMade() throws SQLException {
        SchemaMetadata schema = new SchemaMetadata(connection, "app");
        assertFalse(schema.exists());
        run("CREATE SCHEMA app");
        assertTrue(schema.exists());
    }

    /** The underscore of a name is a wildcard in the metadata's search patterns. */
    @Test
    void aTableWithALikeNameIsNotTheTable() throws SQLException {
        run("CREATE SCHEMA app", "CREATE TABLE app.schemaXhistory (id INTEGER)");
        assertFalse(new SchemaMetadata(connection, "app").hasTable("schema_history"));
    }

    @Test
    void aTableOfAnotherSchemaIsNotTheTable() throws SQLException {
        run("CREATE SCHEMA app", "CREATE SCHEMA other", "CREATE TABLE other.schema_history (id INTEGER)");
        assertFalse(new SchemaMetadata(connection, "app").hasTable("schema_history"));
    }

    @Test
    void aForeignKeyOfTwoColumnsIsNamedOnceAndColumnsAreOrdered() throws SQLException {
        run("CREATE SCHEMA app", "CREATE TABLE app.parent (a INTEGER NOT NULL, b INTEGER NOT NULL, PRIMARY KEY (a, b))",
                "CREATE TABLE app.child (x INTEGER, y INTEGER, CONSTRAINT child_parent FOREIGN KEY (x, y) REFERENCES app.parent (a, b))");
        SchemaMetadata schema = new SchemaMetadata(connection, "app");
        assertEquals(List.of("CHILD_PARENT"), schema.foreignKeysOf("CHILD"));
        assertEquals(Map.of("CHILD_PARENT", List.of("X", "Y")), schema.foreignKeyColumnsOf("CHILD"));
    }

    @Test
    void forCurrentSchemaResolvesSchemaAndCatalogBasedDrivers() throws SQLException {
        SchemaMetadata h2Current = SchemaMetadata.forCurrentSchema(connection);
        assertEquals("PUBLIC", h2Current.resolvedSchema());

        Connection mysqlLike = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        when(mysqlLike.getMetaData()).thenReturn(meta);
        when(meta.supportsSchemasInTableDefinitions()).thenReturn(false);
        when(meta.storesLowerCaseIdentifiers()).thenReturn(true);
        when(mysqlLike.getCatalog()).thenReturn("AppDb");

        SchemaMetadata catalogMeta = SchemaMetadata.forCurrentSchema(mysqlLike);
        assertEquals("appdb", catalogMeta.resolvedSchema());
    }

    // TODO-CASE the current schema is searched with the letters the catalog stores, not folded once more
    @Test
    void theCurrentSchemaIsTakenAsTheCatalogStoresIt() throws SQLException {
        Connection mockConn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        ResultSet rows = mock(ResultSet.class);
        when(mockConn.getMetaData()).thenReturn(meta);
        when(mockConn.getSchema()).thenReturn("MySchema");
        when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
        when(meta.storesLowerCaseIdentifiers()).thenReturn(true);
        when(meta.getTables(any(), any(), anyString(), any())).thenReturn(rows);

        for (SchemaMetadata current : List.of(SchemaMetadata.forCurrentSchema(mockConn), SchemaMetadata.forCurrentSchema(mockConn, PostgresDdl.INSTANCE))) {
            assertEquals("MySchema", current.resolvedSchema());
            current.hasTable("Note");
        }

        verify(meta, times(2)).getTables(any(), eq("MySchema"), eq("note"), any());
    }

    // TODO-CASE a column of times that is restated keeps the type and the digits the catalog has for it
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            MySQL                | DATETIME       | 93   | 26 | 6  | DATETIME(6)
            MySQL                | TIMESTAMP      | 93   | 26 | 6  | TIMESTAMP(6)
            MySQL                | TIME           | 92   | 17 | 6  | TIME(6)
            MariaDB              | DATETIME       | 93   | 26 |    | DATETIME(6)
            MariaDB              | DATETIME       | 93   | 19 |    | DATETIME(0)
            MariaDB              | TIME           | 92   | 17 |    | TIME(6)
            Microsoft SQL Server | datetime2      | 93   | 27 | 7  | datetime2(7)
            Microsoft SQL Server | datetime       | 93   | 23 | 3  | datetime
            Microsoft SQL Server | smalldatetime  | 93   | 16 | 0  | smalldatetime
            Microsoft SQL Server | time           | 92   | 8  | 0  | time(0)
            Microsoft SQL Server | datetimeoffset | -155 | 30 | 3  | datetimeoffset(3)
            DB2/LINUXX8664       | TIME           | 92   | 8  | 0  | TIME
            DB2/LINUXX8664       | TIMESTAMP      | 93   | 32 | 12 | TIMESTAMP(12)
            """)
    void aColumnOfTimesKeepsItsTypeAndDigits(String product, String typeName, int jdbcType, int size, @Nullable Integer digits, String expected) throws SQLException {
        Connection mockConn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        when(mockConn.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn(product);
        when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
        ResultSet column = singleColumnResultSet("at", jdbcType, typeName, size, null);
        when(column.getInt("DECIMAL_DIGITS")).thenReturn(digits == null ? 0 : digits);
        when(column.wasNull()).thenReturn(digits == null);
        when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(column);

        SchemaMetadata schema = new SchemaMetadata(mockConn, "app", PostgresDdl.INSTANCE);

        assertEquals(expected, TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().type());
    }

    // TODO-CASE the ON UPDATE clause the catalog reports is written again with its digits and another clause is refused
    @Test
    void theOnUpdateClauseOfTheCatalogIsWrittenAgain() {
        assertEquals(" ON UPDATE CURRENT_TIMESTAMP(6)", TableRebuild.onUpdate("DEFAULT_GENERATED on update CURRENT_TIMESTAMP(6)"));
        assertEquals(" ON UPDATE CURRENT_TIMESTAMP(3)", TableRebuild.onUpdate("on update current_timestamp(3)"));
        assertEquals(" ON UPDATE CURRENT_TIMESTAMP", TableRebuild.onUpdate("on update current_timestamp()"));
        assertEquals(" ON UPDATE CURRENT_TIMESTAMP", TableRebuild.onUpdate("on update CURRENT_TIMESTAMP"));
        assertThrows(IllegalArgumentException.class, () -> TableRebuild.onUpdate("on update something_else()"));
    }

    // TODO-CASE a restated column says again its declared type, character set, collation, default, ON UPDATE clause and the clauses after its nullability
    @Test
    void aRestatedColumnKeepsWhatTheCatalogSaysOfIt() {
        DdlSyntax.Column name = new DdlSyntax.Column("name", "VARCHAR(20) DEFAULT 'x'", "VARCHAR(20)");
        DdlSyntax.Column restated = TableRebuild.restated(name,
                new TableRebuild.CatalogColumn("varchar(20)", "latin1", "latin1_general_cs", "INVISIBLE", "'it''s NOT NULL'", "char_length(`name`) > 0", null));

        assertEquals("varchar(20) CHARACTER SET latin1 COLLATE latin1_general_cs DEFAULT 'x'", restated.definition());
        assertEquals(" INVISIBLE COMMENT 'it''s NOT NULL' CHECK (char_length(`name`) > 0)", restated.trailing());
        assertFalse(DdlSyntax.hasNotNull(restated.definition()), "the words of a comment are no constraint");
        assertEquals(List.of("ALTER TABLE t MODIFY COLUMN name " + restated.definition() + " NOT NULL" + restated.trailing()),
                MySqlDdl.INSTANCE.setNotNull("t", "name", List.of(restated), List.of()));

        DdlSyntax.Column changed = TableRebuild.restated(new DdlSyntax.Column("at", "DATETIME(3) NOT NULL", "DATETIME(3)"),
                new TableRebuild.CatalogColumn("timestamp(6)", null, null, "DEFAULT_GENERATED on update CURRENT_TIMESTAMP(6)", null, null, null));
        assertEquals("timestamp(6) NOT NULL ON UPDATE CURRENT_TIMESTAMP(6)", changed.definition());
        assertEquals("", changed.trailing());

        DdlSyntax.Column place = TableRebuild.restated(new DdlSyntax.Column("place", "GEOMETRY", "GEOMETRY"),
                new TableRebuild.CatalogColumn("point", null, null, "", null, null, 4326L));
        assertEquals("point", place.definition());
        assertEquals(" SRID 4326", place.trailing());
    }

    // TODO-CASE a generated column and a character set or collation that is no name are refused, not restated
    @Test
    void aColumnThatCannotBeRestatedWholeIsRefused() {
        DdlSyntax.Column column = new DdlSyntax.Column("a", "INTEGER", "INTEGER");
        for (String extra : List.of("VIRTUAL GENERATED", "STORED GENERATED")) {
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.restated(column, new TableRebuild.CatalogColumn("int", null, null, extra, null, null, null)));
        }
        assertThrows(IllegalArgumentException.class,
                () -> TableRebuild.restated(column, new TableRebuild.CatalogColumn("int", "latin1;", null, "", null, null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> TableRebuild.restated(column, new TableRebuild.CatalogColumn("int", null, "a b", "", null, null, null)));
    }

    @Test
    void mapsSqlServerAndBinaryColumnTypesAndSkipsNullColumnNamesInSinglePass() throws SQLException {
        Connection mockConn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        ResultSet rows = mock(ResultSet.class);
        when(mockConn.getMetaData()).thenReturn(meta);
        when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
        when(meta.getSearchStringEscape()).thenReturn("\\");
        when(mockConn.getCatalog()).thenReturn("db");
        when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(rows);

        // 11 rows: null-name skipped, NVARCHAR(20), NVARCHAR(MAX), VARCHAR(MAX), VARBINARY(16), VARBINARY(MAX), BINARY(8), bytea, NCHAR(5), DECIMAL(10,2), identity BIGINT
        when(rows.next()).thenReturn(true, true, true, true, true, true, true, true, true, true, true, false);
        when(rows.getString("TABLE_NAME")).thenReturn("t");
        when(rows.getString("COLUMN_NAME")).thenReturn(
                null, "title", "body", "legacy_max", "raw16", "raw_max", "fixed_bin", "pg_bytes", "code", "amount", "id");
        when(rows.getInt("DATA_TYPE")).thenReturn(
                Types.NVARCHAR, Types.NVARCHAR, Types.VARCHAR, Types.VARBINARY, Types.VARBINARY, Types.BINARY, Types.BINARY, Types.NCHAR, Types.DECIMAL, Types.BIGINT);
        when(rows.getString("TYPE_NAME")).thenReturn(
                "nvarchar", "nvarchar", "varchar", "varbinary", "varbinary", "binary", "bytea", "nchar", "DECIMAL", "BIGINT");
        when(rows.getInt("COLUMN_SIZE")).thenReturn(
                20, Integer.MAX_VALUE / 2, Integer.MAX_VALUE, 16, Integer.MAX_VALUE, 8, Integer.MAX_VALUE, 5, 10, 19);
        when(rows.getInt("DECIMAL_DIGITS")).thenReturn(2);
        when(rows.getInt("NULLABLE")).thenReturn(
                DatabaseMetaData.columnNullable, DatabaseMetaData.columnNullable, DatabaseMetaData.columnNullable,
                DatabaseMetaData.columnNullable, DatabaseMetaData.columnNullable, DatabaseMetaData.columnNullable,
                DatabaseMetaData.columnNullable, DatabaseMetaData.columnNullable, DatabaseMetaData.columnNullable,
                DatabaseMetaData.columnNoNulls);
        when(rows.getString("COLUMN_DEF")).thenReturn(null);
        when(rows.getString("IS_AUTOINCREMENT")).thenReturn("NO", "NO", "NO", "NO", "NO", "NO", "NO", "NO", "NO", "YES");

        SchemaMetadata schema = new SchemaMetadata(mockConn, "dbo");
        List<TableRebuild.TableColumn> columns = TableRebuild.columnsOf(schema, "t", DatabaseProduct.SQLSERVER.columnTypes(), null);

        verify(meta, times(1)).getColumns(any(), any(), anyString(), anyString());
        assertEquals(10, columns.size());
        assertEquals(new DdlSyntax.Column("title", "NVARCHAR(20)", "NVARCHAR(20)"), columns.get(0).column());
        assertEquals(new DdlSyntax.Column("body", "NVARCHAR(MAX)", "NVARCHAR(MAX)"), columns.get(1).column());
        assertEquals(new DdlSyntax.Column("legacy_max", "NVARCHAR(MAX)", "NVARCHAR(MAX)"), columns.get(2).column());
        assertEquals(new DdlSyntax.Column("raw16", "VARBINARY(16)", "VARBINARY(16)"), columns.get(3).column());
        assertEquals(new DdlSyntax.Column("raw_max", "VARBINARY(MAX)", "VARBINARY(MAX)"), columns.get(4).column());
        assertEquals(new DdlSyntax.Column("fixed_bin", "BINARY(8)", "BINARY(8)"), columns.get(5).column());
        assertEquals(new DdlSyntax.Column("pg_bytes", "bytea", "bytea"), columns.get(6).column());
        assertEquals(new DdlSyntax.Column("code", "NCHAR(5)", "NCHAR(5)"), columns.get(7).column());
        assertEquals(new DdlSyntax.Column("amount", "DECIMAL(10, 2)", "DECIMAL(10, 2)"), columns.get(8).column());
        assertEquals(new DdlSyntax.Column("id", "BIGINT IDENTITY NOT NULL", "BIGINT"), columns.get(9).column());
        assertFalse(columns.get(0).identity());
        assertTrue(columns.get(9).identity());
    }

    @Test
    void skipsNullNamesInForeignKeysPlainIndexesAndIndexStatements() throws SQLException {
        Connection mockConn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        ResultSet fks = mock(ResultSet.class);
        ResultSet idx = mock(ResultSet.class);
        ResultSet pks = mock(ResultSet.class);
        when(mockConn.getMetaData()).thenReturn(meta);
        when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
        when(meta.getSearchStringEscape()).thenReturn("\\");
        when(mockConn.getCatalog()).thenReturn("db");
        when(meta.getImportedKeys(any(), any(), anyString())).thenReturn(fks);
        when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenReturn(idx);
        when(meta.getPrimaryKeys(any(), any(), anyString())).thenReturn(pks);

        when(fks.next()).thenReturn(true, true, true, false);
        when(fks.getString("FK_NAME")).thenReturn(null, "fk1", "fk1");
        when(fks.getString("FKCOLUMN_NAME")).thenReturn("c1", null, "c2");
        when(fks.getShort("KEY_SEQ")).thenReturn((short) 1);

        when(idx.next()).thenReturn(true, true, false);
        when(idx.getString("INDEX_NAME")).thenReturn("ix1", "ix1");
        when(idx.getString("COLUMN_NAME")).thenReturn(null, "name");
        when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
        when(idx.getBoolean("NON_UNIQUE")).thenReturn(true);
        when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1);

        when(pks.next()).thenReturn(true, false);
        when(pks.getString("COLUMN_NAME")).thenReturn(null);

        SchemaMetadata schema = new SchemaMetadata(mockConn, "app");
        assertEquals(Map.of("fk1", List.of("c2")), schema.foreignKeyColumnsOf("t"));
        assertEquals(Map.of("ix1", List.of("name")), schema.plainIndexesOf("t"));
        when(idx.next()).thenReturn(true, false);
        when(idx.getString("INDEX_NAME")).thenReturn(null);
        when(idx.getString("COLUMN_NAME")).thenReturn("name");
        assertEquals(List.of(), TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of()));

        when(idx.next()).thenReturn(true, false);
        when(idx.getString("INDEX_NAME")).thenReturn("ix_expr");
        when(idx.getString("COLUMN_NAME")).thenReturn(null);
        assertThrows(IllegalArgumentException.class,
                () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of()));

        when(idx.next()).thenReturn(true, true, false);
        when(idx.getString("INDEX_NAME")).thenReturn("ux_expr", "ux_expr");
        when(idx.getBoolean("NON_UNIQUE")).thenReturn(false, false);
        when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1, (short) 2);
        when(idx.getString("COLUMN_NAME")).thenReturn("a", (String) null);
        assertThrows(IllegalArgumentException.class,
                () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of()));
    }

    @Test
    void rejectsBlankCommentAndUnsafeSqlIdentifiersOrMetadata() throws SQLException {
        assertThrows(IllegalArgumentException.class, () -> new SchemaMetadata(connection, ""));
        assertThrows(IllegalArgumentException.class, () -> new SchemaMetadata(connection, "-"));
        assertThrows(IllegalArgumentException.class, () -> new SchemaMetadata(connection, "--comment"));
        assertThrows(IllegalArgumentException.class, () -> new SchemaMetadata(connection, "app; DROP TABLE x"));

        try (Connection badSchemaConn = mock(Connection.class)) {
            DatabaseMetaData badMeta = mock(DatabaseMetaData.class);
            when(badSchemaConn.getMetaData()).thenReturn(badMeta);
            when(badMeta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(badSchemaConn.getSchema()).thenReturn("--");
            assertThrows(IllegalArgumentException.class, () -> SchemaMetadata.forCurrentSchema(badSchemaConn));
        }

        try (Connection unsafeColConn = mock(Connection.class)) {
            DatabaseMetaData unsafeMeta = mock(DatabaseMetaData.class);
            ResultSet cols = mock(ResultSet.class);
            when(unsafeColConn.getMetaData()).thenReturn(unsafeMeta);
            when(unsafeMeta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(unsafeMeta.getSearchStringEscape()).thenReturn("\\");
            when(unsafeColConn.getCatalog()).thenReturn("db");
            when(unsafeMeta.getColumns(any(), any(), anyString(), anyString())).thenReturn(cols);
            when(cols.next()).thenReturn(true, false);
            when(cols.getString("TABLE_NAME")).thenReturn("t");
            when(cols.getString("COLUMN_NAME")).thenReturn("col; DROP TABLE x");
            SchemaMetadata metadata = new SchemaMetadata(unsafeColConn, "app");
            assertThrows(IllegalArgumentException.class, () -> TableRebuild.columnsOf(metadata, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));

            ResultSet unsafeDefCols = mock(ResultSet.class);
            when(unsafeMeta.getColumns(any(), any(), anyString(), anyString())).thenReturn(unsafeDefCols);
            when(unsafeDefCols.next()).thenReturn(true, false);
            when(unsafeDefCols.getString("TABLE_NAME")).thenReturn("t");
            when(unsafeDefCols.getString("COLUMN_NAME")).thenReturn("c");
            when(unsafeDefCols.getInt("DATA_TYPE")).thenReturn(Types.INTEGER);
            when(unsafeDefCols.getString("TYPE_NAME")).thenReturn("INTEGER");
            when(unsafeDefCols.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
            when(unsafeDefCols.getString("COLUMN_DEF")).thenReturn("0; DROP TABLE t");
            when(unsafeDefCols.getString("IS_AUTOINCREMENT")).thenReturn("NO");
            assertThrows(IllegalArgumentException.class, () -> TableRebuild.columnsOf(metadata, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));

            ResultSet db2BitDataCols = mock(ResultSet.class);
            when(unsafeMeta.getColumns(any(), any(), anyString(), anyString())).thenReturn(db2BitDataCols);
            when(db2BitDataCols.next()).thenReturn(true, false);
            when(db2BitDataCols.getString("TABLE_NAME")).thenReturn("t");
            when(db2BitDataCols.getString("COLUMN_NAME")).thenReturn("bin_col");
            when(db2BitDataCols.getInt("DATA_TYPE")).thenReturn(Types.VARBINARY);
            when(db2BitDataCols.getString("TYPE_NAME")).thenReturn("VARCHAR () FOR BIT DATA");
            when(db2BitDataCols.getInt("COLUMN_SIZE")).thenReturn(32);
            when(db2BitDataCols.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
            when(db2BitDataCols.getString("COLUMN_DEF")).thenReturn(null);
            when(db2BitDataCols.getString("IS_AUTOINCREMENT")).thenReturn("NO");
            assertEquals("VARCHAR (32) FOR BIT DATA",
                    TableRebuild.columnsOf(metadata, "t", DatabaseProduct.DB2.columnTypes(), null).getFirst().column().type());

            ResultSet escapedBreakout = mock(ResultSet.class);
            when(unsafeMeta.getColumns(any(), any(), anyString(), anyString())).thenReturn(escapedBreakout);
            when(escapedBreakout.next()).thenReturn(true, false);
            when(escapedBreakout.getString("TABLE_NAME")).thenReturn("t");
            when(escapedBreakout.getString("COLUMN_NAME")).thenReturn("note");
            when(escapedBreakout.getInt("DATA_TYPE")).thenReturn(Types.VARCHAR);
            when(escapedBreakout.getString("TYPE_NAME")).thenReturn("VARCHAR");
            when(escapedBreakout.getInt("COLUMN_SIZE")).thenReturn(32);
            when(escapedBreakout.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
            when(escapedBreakout.getString("COLUMN_DEF")).thenReturn("'a\\\\'; DROP TABLE t");
            when(escapedBreakout.getString("IS_AUTOINCREMENT")).thenReturn("NO");
            assertThrows(IllegalArgumentException.class, () -> TableRebuild.columnsOf(metadata, "t", DatabaseProduct.MYSQL.columnTypes(), null));
        }

        try (Connection mysqlConn = mock(Connection.class)) {
            DatabaseMetaData mysqlMeta = mock(DatabaseMetaData.class);
            ResultSet mysqlQuotedDef = mock(ResultSet.class);
            when(mysqlConn.getMetaData()).thenReturn(mysqlMeta);
            when(mysqlMeta.getDatabaseProductName()).thenReturn("MySQL");
            when(mysqlMeta.supportsSchemasInTableDefinitions()).thenReturn(false);
            when(mysqlMeta.getSearchStringEscape()).thenReturn("\\");
            when(mysqlMeta.getColumns(any(), any(), anyString(), anyString())).thenReturn(mysqlQuotedDef);
            when(mysqlQuotedDef.next()).thenReturn(true, false);
            when(mysqlQuotedDef.getString("TABLE_NAME")).thenReturn("t");
            when(mysqlQuotedDef.getString("COLUMN_NAME")).thenReturn("note");
            when(mysqlQuotedDef.getInt("DATA_TYPE")).thenReturn(Types.VARCHAR);
            when(mysqlQuotedDef.getString("TYPE_NAME")).thenReturn("VARCHAR");
            when(mysqlQuotedDef.getInt("COLUMN_SIZE")).thenReturn(32);
            when(mysqlQuotedDef.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
            when(mysqlQuotedDef.getString("COLUMN_DEF")).thenReturn("'it\\'s'");
            when(mysqlQuotedDef.getString("IS_AUTOINCREMENT")).thenReturn("NO");
            SchemaMetadata mysqlSchema = new SchemaMetadata(mysqlConn, "app");
            assertEquals("VARCHAR(32) DEFAULT 'it''s'",
                    TableRebuild.columnsOf(mysqlSchema, "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().definition());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"PostgreSQL", "DB2/LINUXX8664", "Oracle", "Microsoft SQL Server", "H2"})
    void ansiProductsRejectBackslashBreakoutAndAcceptLiteralTrailingBackslash(String productName) throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn(productName);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");

            ResultSet breakout = singleColumnResultSet("note", Types.VARCHAR, "VARCHAR", 64, "'\\'; DROP TABLE users; -- '");
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(breakout);
            assertThrows(IllegalArgumentException.class, () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));

            ResultSet drivePath = singleColumnResultSet("path", Types.VARCHAR, "VARCHAR", 64, "'C:\\'");
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(drivePath);
            assertEquals("VARCHAR(64) DEFAULT 'C:\\'",
                    TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().definition());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0 #",
            "(SELECT 1)",
            "pg_read_file('/etc/passwd')",
            "0, evil INT",
            "0) DROP TABLE t (",
            "0; DROP TABLE t",
            "'a' || (SELECT 1)",
            "E'\\''; DROP TABLE users; -- '",
            "(E'\\''; DROP TABLE users; -- ')::text",
            "0::INT DEFAULT query_to_xml('DROP TABLE users', true, false, '')",
            "0::VARCHAR(10) REFERENCES secret(id)",
            "0::INT CHECK (is_admin)",
            "0::INT PRIMARY KEY",
            "0::DEFAULT pg_read_file('/etc/passwd')",
            "X'GG'",
            "X'12''34'",
            "B'102'",
            "B'01''10'"})
    void unsafeDefaultExpressionsAreRejectedByAllowlist(String unsafeDefault) throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn("PostgreSQL");
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            ResultSet cols = singleColumnResultSet("c", Types.INTEGER, "INTEGER", 10, unsafeDefault);
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(cols);
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");
            assertThrows(IllegalArgumentException.class, () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "'active'",
            "CURRENT_TIMESTAMP",
            "current_timestamp()",
            "((0))",
            "(N'abc')",
            "(getdate())",
            "nextval('seq'::regclass)",
            "TIMESTAMP '2026-01-01 00:00:00'",
            "'active'::character varying",
            "(-1)::integer"})
    void legitimateDefaultExpressionsAreAccepted(String validDefault) throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn("PostgreSQL");
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            ResultSet cols = singleColumnResultSet("c", Types.INTEGER, "INTEGER", 10, validDefault);
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(cols);
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");
            assertEquals("INTEGER DEFAULT " + validDefault,
                    TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().definition());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INTERVAL DAY(2) TO SECOND(6)",
            "INTERVAL YEAR(2) TO MONTH",
            "TIMESTAMP(6) WITH LOCAL TIME ZONE",
            "TIMESTAMP(6) WITH TIME ZONE",
            "_text",
            "_int4",
            "integer[]",
            "character varying(50)[]",
            "text[][]",
            "ENUM('a','b')",
            "SET('x','y')",
            "int unsigned",
            "bigint identity",
            "int identity",
            "VARCHAR () FOR BIT DATA",
            "CHAR () FOR BIT DATA",
            "BINARY LARGE OBJECT",
            "LONG VARCHAR"})
    void legitimateDatabaseTypeNamesAcrossAllProductsAreAccepted(String typeName) throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            ResultSet cols = singleColumnResultSet("c", Types.OTHER, typeName, 0, null);
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(cols);
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");
            assertEquals(typeName, TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().type());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INT; DROP TABLE t",
            "ENUM('a'); DROP TABLE t",
            "INT -- c",
            "INT /* c */",
            "INT # c",
            "ENUM('a\\')",
            "INT((1))",
            "INT DROP TABLE t",
            "VARCHAR(10) REFERENCES secret(id)",
            "DEFAULT pg_read_file('/etc/passwd')",
            "INT CHECK (is_admin)",
            "INT PRIMARY KEY",
            "query_to_xml('SELECT 1')",
            "VARCHAR()",
            "INT UNSIGNED REFERENCES secret(id)",
            "ENUM('a',)",
            "ENUM(123)",
            "INT\n",
            "VARCHAR(10)\r",
            "INT\tUNSIGNED",
            "INT\u000B",
            "INT\f"})
    void unsafeDatabaseTypeNamesAreRejected(String badTypeName) throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            ResultSet cols = singleColumnResultSet("c", Types.OTHER, badTypeName, 0, null);
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(cols);
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");
            assertThrows(IllegalArgumentException.class, () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));
        }
    }

    private static ResultSet singleColumnResultSet(String columnName, int jdbcType, String typeName, int size, @Nullable String defaultExpr) throws SQLException {
        ResultSet cols = mock(ResultSet.class);
        when(cols.next()).thenReturn(true, false);
        when(cols.getString("TABLE_NAME")).thenReturn("t");
        when(cols.getString("COLUMN_NAME")).thenReturn(columnName);
        when(cols.getInt("DATA_TYPE")).thenReturn(jdbcType);
        when(cols.getString("TYPE_NAME")).thenReturn(typeName);
        when(cols.getInt("COLUMN_SIZE")).thenReturn(size);
        when(cols.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
        when(cols.getString("COLUMN_DEF")).thenReturn(defaultExpr);
        when(cols.getString("IS_AUTOINCREMENT")).thenReturn("NO");
        return cols;
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    void hasIndexChecksCaseInsensitivelyIgnoresStatisticsAndValidatesIdentifiers() throws SQLException {
        run("CREATE SCHEMA app",
                "CREATE TABLE app.note (id INTEGER PRIMARY KEY, body VARCHAR(40))",
                "CREATE INDEX app.note_body_ix ON app.note (body)");
        SchemaMetadata h2 = new SchemaMetadata(connection, "app", DatabaseProduct.H2.ddl());
        assertTrue(h2.hasIndex("note", "note_body_ix"));
        assertTrue(h2.hasIndex("NOTE", "NOTE_BODY_IX"));
        assertTrue(h2.hasIndex("Note", "Note_Body_Ix"));
        assertFalse(h2.hasIndex("note", "missing_ix"));

        assertThrows(IllegalArgumentException.class, () -> h2.hasIndex("", "note_body_ix"));
        assertThrows(IllegalArgumentException.class, () -> h2.hasIndex("note; DROP TABLE x", "note_body_ix"));
        assertThrows(IllegalArgumentException.class, () -> h2.hasIndex("note", "1bad"));
        assertThrows(IllegalArgumentException.class, () -> h2.hasIndex("note", "ix-bad"));

        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            ResultSet statsOnly = mock(ResultSet.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.storesUpperCaseIdentifiers()).thenReturn(true);
            when(mockConn.getCatalog()).thenReturn("db");
            when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenReturn(statsOnly);
            when(statsOnly.next()).thenReturn(true, false);
            when(statsOnly.getString("INDEX_NAME")).thenReturn("NOTE_BODY_IX");
            when(statsOnly.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexStatistic);
            SchemaMetadata mockSchema = new SchemaMetadata(mockConn, "app", DatabaseProduct.H2.ddl());
            assertFalse(mockSchema.hasIndex("note", "note_body_ix"));
        }
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0006")
    void indexStatementsDelegateToDdlSyntaxAndValidateInputs() throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            when(meta.getPrimaryKeys(any(), any(), anyString())).thenAnswer(_ -> {
                ResultSet pks = mock(ResultSet.class);
                when(pks.next()).thenReturn(true, false);
                when(pks.getString("COLUMN_NAME")).thenReturn("id");
                when(pks.getShort("KEY_SEQ")).thenReturn((short) 1);
                when(pks.getString("PK_NAME")).thenReturn("pk_t");
                return pks;
            });
            when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(_ -> {
                ResultSet idx = mock(ResultSet.class);
                when(idx.next()).thenReturn(true, true, true, true, true, false);
                when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
                when(idx.getString("INDEX_NAME")).thenReturn("pk_idx", "ix_dropped", "ix_mixed", "ix_mixed", "ux_code");
                when(idx.getBoolean("NON_UNIQUE")).thenReturn(false, true, true, true, false);
                when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1, (short) 1, (short) 1, (short) 2, (short) 1);
                when(idx.getString("COLUMN_NAME")).thenReturn("id", "gone", "a", "b", "code");
                when(idx.getString("ASC_OR_DESC")).thenReturn("A", "A", "A", "D", "A");
                when(idx.getString("FILTER_CONDITION")).thenReturn(null);
                return idx;
            });

            SchemaMetadata schema = new SchemaMetadata(mockConn, "app", DatabaseProduct.H2.ddl());
            assertEquals(List.of(
                    "ALTER TABLE app.t ADD CONSTRAINT pk_t PRIMARY KEY (id)",
                    "CREATE INDEX app.ix_mixed ON app.t (a, b DESC)",
                    "CREATE UNIQUE INDEX app.ux_code ON app.t (code)"),
                    TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of("gone")));
            assertEquals(List.of(
                    "ALTER TABLE app.t ADD CONSTRAINT pk_t PRIMARY KEY (id)",
                    "CREATE INDEX ix_mixed ON app.t (a, b DESC)",
                    "CREATE UNIQUE INDEX ux_code ON app.t (code)"),
                    TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.POSTGRESQL.ddl(), List.of("gone")));

            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, "t", "app.t", DatabaseProduct.H2.ddl(), List.of()));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, "t", "app; DROP TABLE x", DatabaseProduct.H2.ddl(), List.of()));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, "t; DROP TABLE x --", "app", DatabaseProduct.H2.ddl(), List.of()));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, nullValue(), "app", DatabaseProduct.H2.ddl(), List.of()));
            assertEquals(List.of(
                    "ALTER TABLE t ADD CONSTRAINT pk_t PRIMARY KEY (id)",
                    "CREATE INDEX ix_mixed ON t (a, b DESC)",
                    "CREATE UNIQUE INDEX ux_code ON t (code)"),
                    TableRebuild.indexStatements(schema, "t", null, DatabaseProduct.H2.ddl(), List.of("gone")));

            when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(_ -> {
                ResultSet idx = mock(ResultSet.class);
                when(idx.next()).thenReturn(true, false);
                when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
                when(idx.getString("INDEX_NAME")).thenReturn("SYS_NC00004$");
                when(idx.getBoolean("NON_UNIQUE")).thenReturn(true);
                when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1);
                when(idx.getString("COLUMN_NAME")).thenReturn("a");
                when(idx.getString("ASC_OR_DESC")).thenReturn("A");
                when(idx.getString("FILTER_CONDITION")).thenReturn(null);
                return idx;
            });
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.ORACLE.ddl(), List.of()));
        }
    }

    @Test
    void indexStatementsRejectFilteredIndexesWithoutEchoingFilterCondition() throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            ResultSet pks = mock(ResultSet.class);
            ResultSet idx = mock(ResultSet.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            when(meta.getPrimaryKeys(any(), any(), anyString())).thenReturn(pks);
            when(pks.next()).thenReturn(false);
            when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenReturn(idx);
            when(idx.next()).thenReturn(true, false);
            when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
            when(idx.getString("INDEX_NAME")).thenReturn("ix_filtered");
            when(idx.getBoolean("NON_UNIQUE")).thenReturn(true);
            when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1);
            when(idx.getString("COLUMN_NAME")).thenReturn("a");
            when(idx.getString("ASC_OR_DESC")).thenReturn("A");
            when(idx.getString("FILTER_CONDITION")).thenReturn("secret_col = 1");

            SchemaMetadata schema = new SchemaMetadata(mockConn, "app", DatabaseProduct.POSTGRESQL.ddl());
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.POSTGRESQL.ddl(), List.of()));
            assertFalse(failure.getMessage().contains("secret_col"), failure.getMessage());
        }
    }

    @Test
    void ddlConstructorsRejectNullAndHonorEscapingRuleOverProductName() throws SQLException {
        assertThrows(NullPointerException.class, () -> new SchemaMetadata(connection, "app", nullValue()));
        assertThrows(NullPointerException.class, () -> SchemaMetadata.forCurrentSchema(connection, nullValue()));

        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(mockConn.getSchema()).thenReturn("app");
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");

            when(meta.getDatabaseProductName()).thenReturn("PostgreSQL");
            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("note", Types.VARCHAR, "VARCHAR", 32, "'it\\'s'"));
            assertEquals("VARCHAR(32) DEFAULT 'it''s'",
                    TableRebuild.columnsOf(new SchemaMetadata(mockConn, "app", MySqlDdl.INSTANCE),
                            "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().definition());
            assertEquals("VARCHAR(32) DEFAULT 'it''s'",
                    TableRebuild.columnsOf(SchemaMetadata.forCurrentSchema(mockConn, MySqlDdl.INSTANCE),
                            "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().definition());

            when(meta.getDatabaseProductName()).thenReturn("MySQL");
            SchemaMetadata pgByArg = new SchemaMetadata(mockConn, "app", PostgresDdl.INSTANCE);
            SchemaMetadata pgCurrentByArg = SchemaMetadata.forCurrentSchema(mockConn, PostgresDdl.INSTANCE);
            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("note", Types.VARCHAR, "VARCHAR", 64, "'\\'; DROP TABLE users; -- '"));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(pgByArg, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(pgCurrentByArg, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("path", Types.VARCHAR, "VARCHAR", 64, "'C:\\'"));
            assertEquals("VARCHAR(64) DEFAULT 'C:\\'",
                    TableRebuild.columnsOf(pgByArg, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().definition());
            assertEquals("VARCHAR(64) DEFAULT 'C:\\'",
                    TableRebuild.columnsOf(pgCurrentByArg, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().definition());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "UnknownDatabaseEngine"})
    void legacyConstructorsFallBackToNoBackslashEscapingWhenProductNameIsNullOrUnknown(String productName) throws SQLException {
        String reported = productName.isEmpty() ? null : productName;
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn(reported);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(mockConn.getSchema()).thenReturn("app");
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");

            SchemaMetadata named = new SchemaMetadata(mockConn, "app");
            SchemaMetadata current = SchemaMetadata.forCurrentSchema(mockConn);

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("note", Types.VARCHAR, "VARCHAR", 64, "'\\'; DROP TABLE users; -- '"));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(named, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(current, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null));

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("path", Types.VARCHAR, "VARCHAR", 64, "'C:\\'"));
            assertEquals("VARCHAR(64) DEFAULT 'C:\\'",
                    TableRebuild.columnsOf(named, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().definition());
            assertEquals("VARCHAR(64) DEFAULT 'C:\\'",
                    TableRebuild.columnsOf(current, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null).getFirst().column().definition());
        }
    }

    @Test
    void mysqlNoBackslashEscapesSessionModeTreatsBackslashAsLiteral() throws SQLException {
        try (Connection mysqlConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            Statement stmt = mock(Statement.class);
            ResultSet modeRs = mock(ResultSet.class);
            when(mysqlConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn("MySQL");
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(false);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mysqlConn.createStatement()).thenReturn(stmt);
            String query = DatabaseProduct.MYSQL.ddl().sessionBackslashEscapesQuery().orElseThrow();
            when(stmt.executeQuery(query)).thenReturn(modeRs);
            when(modeRs.next()).thenReturn(true, false);
            when(modeRs.getInt(1)).thenReturn(0);

            SchemaMetadata schema = new SchemaMetadata(mysqlConn, "app");

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("path", Types.VARCHAR, "VARCHAR", 64, "'C:\\'"));
            assertEquals("VARCHAR(64) DEFAULT 'C:\\'",
                    TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().definition());

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("quote", Types.VARCHAR, "VARCHAR", 64, "'\\'''"));
            assertEquals("VARCHAR(64) DEFAULT '\\'''",
                    TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().definition());

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("note", Types.VARCHAR, "VARCHAR", 64, "'\\'; DROP TABLE users; -- '"));
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null));

            ResultSet underscoreRows = mock(ResultSet.class);
            when(underscoreRows.next()).thenReturn(true, true, false);
            when(underscoreRows.getString("TABLE_NAME")).thenReturn("migXnbe", "mig_nbe");
            when(underscoreRows.getString("COLUMN_NAME")).thenReturn("p");
            when(underscoreRows.getInt("DATA_TYPE")).thenReturn(Types.VARCHAR);
            when(underscoreRows.getString("TYPE_NAME")).thenReturn("VARCHAR");
            when(underscoreRows.getInt("COLUMN_SIZE")).thenReturn(20);
            when(underscoreRows.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
            when(underscoreRows.getString("COLUMN_DEF")).thenReturn("'C:\\'");
            when(underscoreRows.getString("IS_AUTOINCREMENT")).thenReturn("NO");
            when(meta.getColumns(org.mockito.ArgumentMatchers.eq("app"), org.mockito.ArgumentMatchers.isNull(),
                    org.mockito.ArgumentMatchers.eq("mig_nbe"), org.mockito.ArgumentMatchers.eq("%")))
                    .thenReturn(underscoreRows);
            List<TableRebuild.TableColumn> migCols = TableRebuild.columnsOf(schema, "mig_nbe", DatabaseProduct.MYSQL.columnTypes(), null);
            assertEquals(1, migCols.size());
            assertEquals("p", migCols.getFirst().column().name());
            assertEquals("VARCHAR(20) DEFAULT 'C:\\'", migCols.getFirst().column().definition());
            verify(meta).getColumns(org.mockito.ArgumentMatchers.eq("app"), org.mockito.ArgumentMatchers.isNull(),
                    org.mockito.ArgumentMatchers.eq("mig_nbe"), org.mockito.ArgumentMatchers.eq("%"));
        }
    }

    @Test
    void isNoBackslashEscapesSessionPropagatesSqlExceptionInsteadOfFailingOpen() throws SQLException {
        try (Connection mysqlConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            Statement stmt = mock(Statement.class);
            when(mysqlConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn("MySQL");
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(false);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mysqlConn.createStatement()).thenReturn(stmt);
            String query = DatabaseProduct.MYSQL.ddl().sessionBackslashEscapesQuery().orElseThrow();
            when(stmt.executeQuery(query)).thenThrow(new SQLException("sql_mode query failed"));

            assertThrows(SQLException.class, () -> new SchemaMetadata(mysqlConn, "app"));
        }
    }

    @Test
    void mapsBlobLongVarbinaryDateAndRejectsDollarIdentifiersAndInvalidBackslashFlag() throws SQLException {
        assertThrows(IllegalArgumentException.class, () -> new SchemaMetadata(connection, "app$bad"));

        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            ResultSet rows = mock(ResultSet.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(rows);

            when(rows.next()).thenReturn(true, true, true, true, true, true, false);
            when(rows.getString("TABLE_NAME")).thenReturn("t");
            when(rows.getString("COLUMN_NAME")).thenReturn("b1", "b2", "d1", "n1", "bit1", "cbit");
            when(rows.getInt("DATA_TYPE")).thenReturn(Types.BLOB, Types.LONGVARBINARY, Types.DATE, Types.NCHAR, Types.VARBINARY, Types.BINARY);
            when(rows.getString("TYPE_NAME")).thenReturn("blob", "longvarbinary", "date", "nchar", "VARCHAR () FOR BIT DATA", "CHAR () FOR BIT DATA");
            when(rows.getInt("COLUMN_SIZE")).thenReturn(0, 0, 10, 7, 24, 12);
            when(rows.getInt("NULLABLE")).thenReturn(DatabaseMetaData.columnNullable);
            when(rows.getString("COLUMN_DEF")).thenReturn(null);
            when(rows.getString("IS_AUTOINCREMENT")).thenReturn("NO");

            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");
            List<TableRebuild.TableColumn> cols = TableRebuild.columnsOf(schema, "t", DatabaseProduct.POSTGRESQL.columnTypes(), null);
            assertEquals("BYTEA", cols.get(0).column().type());
            assertEquals("BYTEA", cols.get(1).column().type());
            assertEquals("DATE", cols.get(2).column().type());
            assertEquals("NCHAR(7)", cols.get(3).column().type());
            assertEquals("VARCHAR (24) FOR BIT DATA", cols.get(4).column().type());
            assertEquals("CHAR (12) FOR BIT DATA", cols.get(5).column().type());

            ResultSet rawCols = singleColumnResultSet("r", Types.VARBINARY, "raw", 16, null);
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(rawCols);
            assertEquals("RAW(16)", TableRebuild.columnsOf(schema, "t", DatabaseProduct.ORACLE.columnTypes(), null).getFirst().column().type());
        }

        try (Connection badFlagConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            Statement stmt = mock(Statement.class);
            ResultSet flagRs = mock(ResultSet.class);
            when(badFlagConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn("MySQL");
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(false);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(badFlagConn.createStatement()).thenReturn(stmt);
            String query = DatabaseProduct.MYSQL.ddl().sessionBackslashEscapesQuery().orElseThrow();
            when(stmt.executeQuery(query)).thenReturn(flagRs);
            when(flagRs.next()).thenReturn(true, false);
            when(flagRs.getInt(1)).thenReturn(2);
            when(flagRs.wasNull()).thenReturn(false);
            assertThrows(SQLException.class, () -> new SchemaMetadata(badFlagConn, "app"));
        }
    }

    @Test
    void mysqlRejectsBackslashEscapesInsideHexAndBitDefaults() throws SQLException {
        try (Connection mysqlConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mysqlConn.getMetaData()).thenReturn(meta);
            when(meta.getDatabaseProductName()).thenReturn("MySQL");
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(false);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            SchemaMetadata schema = new SchemaMetadata(mysqlConn, "app");

            for (String badLiteral : List.of("X'12\\'34'", "B'01\\\\'", "X'12''34'", "B'01''10'")) {
                when(meta.getColumns(any(), any(), anyString(), anyString()))
                        .thenAnswer(_ -> singleColumnResultSet("raw_col", Types.VARCHAR, "VARCHAR", 16, badLiteral));
                assertThrows(IllegalArgumentException.class,
                        () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null),
                        badLiteral);
            }
        }
    }

    @Test
    void rejectsInvalidEnumLiteralWithoutEchoingOriginalValueAndFormatsDecimalModifier() throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app");

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("e", Types.OTHER, "ENUM('secret_val\\')", 0, null));
            IllegalArgumentException badEscape = assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null));
            assertFalse(badEscape.getMessage().contains("secret_val"), badEscape.getMessage());

            when(meta.getColumns(any(), any(), anyString(), anyString()))
                    .thenAnswer(_ -> singleColumnResultSet("e", Types.OTHER, "ENUM('unterminated_secret)", 0, null));
            IllegalArgumentException unterminated = assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null));
            assertFalse(unterminated.getMessage().contains("unterminated_secret"), unterminated.getMessage());

            ResultSet decimalCols = singleColumnResultSet("amt", Types.DECIMAL, "DECIMAL UNSIGNED", 10, null);
            when(decimalCols.getInt("DECIMAL_DIGITS")).thenReturn(2);
            when(meta.getColumns(any(), any(), anyString(), anyString())).thenReturn(decimalCols);
            assertEquals("DECIMAL(10, 2) UNSIGNED",
                    TableRebuild.columnsOf(schema, "t", DatabaseProduct.MYSQL.columnTypes(), null).getFirst().column().type());
        }
    }

    @Test
    void forCurrentSchemaChecksNullAndFallsBackToUserNameWhenSchemaIsNull() throws SQLException {
        assertThrows(NullPointerException.class, () -> SchemaMetadata.forCurrentSchema(nullValue()));
        assertThrows(NullPointerException.class, () -> SchemaMetadata.forCurrentSchema(nullValue(), DatabaseProduct.H2.ddl()));

        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.storesUpperCaseIdentifiers()).thenReturn(true);
            when(mockConn.getSchema()).thenReturn(null);
            when(meta.getUserName()).thenReturn("app_user");

            SchemaMetadata resolved = SchemaMetadata.forCurrentSchema(mockConn);
            assertEquals("APP_USER", resolved.resolvedSchema());
        }
    }

    @Test
    void indexStatementsRejectInvalidSequencesOrdinalsSortDirectionsAndUniquenessConflicts() throws SQLException {
        try (Connection mockConn = mock(Connection.class)) {
            DatabaseMetaData meta = mock(DatabaseMetaData.class);
            when(mockConn.getMetaData()).thenReturn(meta);
            when(meta.supportsSchemasInTableDefinitions()).thenReturn(true);
            when(meta.getSearchStringEscape()).thenReturn("\\");
            when(mockConn.getCatalog()).thenReturn("db");
            SchemaMetadata schema = new SchemaMetadata(mockConn, "app", DatabaseProduct.H2.ddl());

            // Invalid KEY_SEQ values: <= 0, duplicate, non-contiguous gap.
            for (short[] seqs : List.of(new short[] {0}, new short[] {-1}, new short[] {1, 1}, new short[] {1, 3})) {
                when(meta.getPrimaryKeys(any(), any(), anyString())).thenAnswer(_ -> {
                    ResultSet pks = mock(ResultSet.class);
                    if (seqs.length == 1) {
                        when(pks.next()).thenReturn(true, false);
                        when(pks.getString("COLUMN_NAME")).thenReturn("id");
                        when(pks.getShort("KEY_SEQ")).thenReturn(seqs[0]);
                    } else {
                        when(pks.next()).thenReturn(true, true, false);
                        when(pks.getString("COLUMN_NAME")).thenReturn("id", "id2");
                        when(pks.getShort("KEY_SEQ")).thenReturn(seqs[0], seqs[1]);
                    }
                    when(pks.getString("PK_NAME")).thenReturn("pk_t");
                    return pks;
                });
                when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(_ -> {
                    ResultSet idx = mock(ResultSet.class);
                    when(idx.next()).thenReturn(false);
                    return idx;
                });
                assertThrows(IllegalArgumentException.class,
                        () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of()));
            }

            // Empty PKs for index checks.
            when(meta.getPrimaryKeys(any(), any(), anyString())).thenAnswer(_ -> {
                ResultSet pks = mock(ResultSet.class);
                when(pks.next()).thenReturn(false);
                return pks;
            });

            // Invalid ORDINAL_POSITION values: <= 0, duplicate, gap.
            for (short[] ords : List.of(new short[] {0}, new short[] {-1}, new short[] {1, 1}, new short[] {1, 3})) {
                when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(_ -> {
                    ResultSet idx = mock(ResultSet.class);
                    if (ords.length == 1) {
                        when(idx.next()).thenReturn(true, false);
                        when(idx.getString("COLUMN_NAME")).thenReturn("a");
                        when(idx.getShort("ORDINAL_POSITION")).thenReturn(ords[0]);
                    } else {
                        when(idx.next()).thenReturn(true, true, false);
                        when(idx.getString("COLUMN_NAME")).thenReturn("a", "b");
                        when(idx.getShort("ORDINAL_POSITION")).thenReturn(ords[0], ords[1]);
                    }
                    when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
                    when(idx.getString("INDEX_NAME")).thenReturn("ix_bad");
                    when(idx.getBoolean("NON_UNIQUE")).thenReturn(true);
                    when(idx.getString("ASC_OR_DESC")).thenReturn("A");
                    when(idx.getString("FILTER_CONDITION")).thenReturn(null);
                    return idx;
                });
                assertThrows(IllegalArgumentException.class,
                        () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of()));
            }

            // Unsupported ASC_OR_DESC values ("I" for Db2 INCLUDE, "X").
            for (String dir : List.of("I", "X")) {
                when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(_ -> {
                    ResultSet idx = mock(ResultSet.class);
                    when(idx.next()).thenReturn(true, false);
                    when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
                    when(idx.getString("INDEX_NAME")).thenReturn("ix_dir");
                    when(idx.getBoolean("NON_UNIQUE")).thenReturn(true);
                    when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1);
                    when(idx.getString("COLUMN_NAME")).thenReturn("a");
                    when(idx.getString("ASC_OR_DESC")).thenReturn(dir);
                    when(idx.getString("FILTER_CONDITION")).thenReturn(null);
                    return idx;
                });
                assertThrows(IllegalArgumentException.class,
                        () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.DB2.ddl(), List.of()), dir);
            }

            // Conflicting NON_UNIQUE flags on the same index.
            when(meta.getIndexInfo(any(), any(), anyString(), anyBoolean(), anyBoolean())).thenAnswer(_ -> {
                ResultSet idx = mock(ResultSet.class);
                when(idx.next()).thenReturn(true, true, false);
                when(idx.getShort("TYPE")).thenReturn(DatabaseMetaData.tableIndexOther);
                when(idx.getString("INDEX_NAME")).thenReturn("ix_conflict", "ix_conflict");
                when(idx.getBoolean("NON_UNIQUE")).thenReturn(true, false);
                when(idx.getShort("ORDINAL_POSITION")).thenReturn((short) 1, (short) 2);
                when(idx.getString("COLUMN_NAME")).thenReturn("a", "b");
                when(idx.getString("ASC_OR_DESC")).thenReturn("A", "A");
                when(idx.getString("FILTER_CONDITION")).thenReturn(null);
                return idx;
            });
            assertThrows(IllegalArgumentException.class,
                    () -> TableRebuild.indexStatements(schema, "t", "app", DatabaseProduct.H2.ddl(), List.of()));
        }
    }

    @Test
    void rejectsEmptyBitLiteralAndNonAsciiHexLiteralInColumnDefaults() {
        assertThrows(IllegalArgumentException.class, () -> TableRebuild.normalizeSafeDefaultExpression("B''", false));
        assertThrows(IllegalArgumentException.class, () -> TableRebuild.normalizeSafeDefaultExpression("b''", false));
        assertThrows(IllegalArgumentException.class, () -> TableRebuild.normalizeSafeDefaultExpression("X'" + ARABIC_INDIC_DIGITS + "'", false));
        assertThrows(IllegalArgumentException.class, () -> TableRebuild.normalizeSafeDefaultExpression("x'" + FULLWIDTH_DIGITS + "'", false));
        assertEquals("X'0A1F'", TableRebuild.normalizeSafeDefaultExpression("X'0A1F'", false));
        assertEquals("B'01'", TableRebuild.normalizeSafeDefaultExpression("B'01'", false));
    }
}
