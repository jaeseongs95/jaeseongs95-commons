// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.transaction.SqlErrors;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestDatabase;

/** Executes {@link CommonSql}-compiled statements via JDBC {@link PreparedStatement} on the active test database. */
@VeridgerKind("INT")
@DatabaseTest
class CommonSqlDatabaseTest {
    private static final String SCHEMA = "commons_test";
    private static final String TABLE = "common_sql_test";
    private static final String QUALIFIED = SCHEMA + "." + TABLE;
    private static final String PLAIN_INDEX = "common_sql_ix";
    private static final String UNIQUE_INDEX = "common_sql_uq";
    private static final String UTF8_SAMPLE = "한글😀";

    private final DatabaseProduct product = TestDatabase.product();
    private final ColumnTypes types = product.columnTypes();
    private Connection connection;

    @BeforeEach
    void createTable() throws SQLException {
        connection = TestDatabase.connect();
        ensureSchema(connection);
        drop(connection, TABLE);
        JdbcClient jdbc = jdbc(connection);
        jdbc.sql("CREATE TABLE " + QUALIFIED + " ("
                + "id " + types.bigintType() + " NOT NULL PRIMARY KEY, "
                + "code " + types.textType(40) + " NOT NULL, "
                + "title " + types.personTextType(40) + ", "
                + "note " + types.textType(40) + ", "
                + "flag " + types.booleanType() + " NOT NULL, "
                + "made_at " + types.timestampType()
                + ")").update();
    }

    @AfterEach
    void dropTable() throws SQLException {
        if (connection == null) {
            return;
        }
        try (Connection closed = connection) {
            drop(closed, TABLE);
        }
    }

    @Test
    @VeridgerCase("CF-TC-INT-0005")
    void createsAndDropsPlainAndUniqueIndexesAndVerifiesMetadata() throws SQLException {
        CompiledQuery createPlain = CommonSql.compile(
                product,
                "CREATE INDEX " + SCHEMA + "." + PLAIN_INDEX + " ON " + QUALIFIED + " (code ASC, id DESC)");
        CompiledQuery createUnique = CommonSql.compile(
                product,
                "CREATE UNIQUE INDEX " + SCHEMA + "." + UNIQUE_INDEX + " ON " + QUALIFIED + " (code ASC)");

        executeUpdate(createPlain, Map.of());
        executeUpdate(createUnique, Map.of());

        Set<String> indexesAfterCreate = indexNames(connection, TABLE);
        assertTrue(indexesAfterCreate.contains(PLAIN_INDEX), indexesAfterCreate.toString());
        assertTrue(indexesAfterCreate.contains(UNIQUE_INDEX), indexesAfterCreate.toString());

        CompiledQuery dropPlain = CommonSql.compile(
                product,
                "DROP INDEX " + SCHEMA + "." + PLAIN_INDEX + " ON " + QUALIFIED);
        CompiledQuery dropUnique = CommonSql.compile(
                product,
                "DROP INDEX " + SCHEMA + "." + UNIQUE_INDEX + " ON " + QUALIFIED);

        executeUpdate(dropPlain, Map.of());
        executeUpdate(dropUnique, Map.of());

        Set<String> indexesAfterDrop = indexNames(connection, TABLE);
        assertFalse(indexesAfterDrop.contains(PLAIN_INDEX), indexesAfterDrop.toString());
        assertFalse(indexesAfterDrop.contains(UNIQUE_INDEX), indexesAfterDrop.toString());
    }

    @Test
    @VeridgerCase("CF-TC-INT-0005")
    void executesDmlJoinGroupHavingNullsOrderingAndUnionAll() throws SQLException {
        CompiledQuery insert = CommonSql.compile(
                product,
                "INSERT INTO " + QUALIFIED + " (id, code, title, note, flag, made_at) VALUES (:id, :code, :title, :note, :flag, :madeAt)");
        LocalDateTime ts = LocalDateTime.of(2026, 1, 15, 10, 20, 30, 123_000_000);
        executeUpdate(insert, params("id", 1L, "code", "alpha", "title", "g1", "note", "b", "flag", true, "madeAt", ts));
        executeUpdate(insert, params("id", 2L, "code", "beta", "title", "g1", "note", null, "flag", false, "madeAt", ts));
        executeUpdate(insert, params("id", 3L, "code", "gamma", "title", "g2", "note", "a", "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));

        CompiledQuery update = CommonSql.compile(
                product,
                "UPDATE " + QUALIFIED + " SET title = :title WHERE id = :id");
        assertEquals(1, executeUpdate(update, params("title", "g1", "id", 3L)));

        CompiledQuery nullsFirst = CommonSql.compile(
                product,
                "SELECT id FROM " + QUALIFIED + " ORDER BY note ASC NULLS FIRST, id ASC");
        assertEquals(List.of(2L, 3L, 1L), queryLongs(nullsFirst, Map.of()));

        CompiledQuery nullsLast = CommonSql.compile(
                product,
                "SELECT id FROM " + QUALIFIED + " ORDER BY note DESC NULLS LAST, id ASC");
        assertEquals(List.of(1L, 3L, 2L), queryLongs(nullsLast, Map.of()));

        CompiledQuery selfJoin = CommonSql.compile(
                product,
                "SELECT a.id FROM " + QUALIFIED + " a INNER JOIN " + QUALIFIED + " b ON a.id = b.id "
                        + "WHERE a.flag = TRUE AND b.note IS NOT NULL ORDER BY a.id ASC");
        assertEquals(List.of(1L, 3L), queryLongs(selfJoin, Map.of()));

        CompiledQuery grouped = CommonSql.compile(
                product,
                "SELECT title, COUNT(*) FROM " + QUALIFIED + " GROUP BY title HAVING COUNT(*) > 2");
        assertEquals(List.of(3L), queryColumn(grouped, Map.of(), rs -> rs.getLong(2)));

        CompiledQuery union = CommonSql.compile(
                product,
                "SELECT id FROM " + QUALIFIED + " WHERE flag = FALSE "
                        + "UNION ALL SELECT id FROM " + QUALIFIED + " WHERE made_at IS NULL ORDER BY id ASC");
        assertEquals(List.of(2L, 3L), queryLongs(union, Map.of()));

        CompiledQuery delete = CommonSql.compile(
                product,
                "DELETE FROM " + QUALIFIED + " WHERE id = :id");
        assertEquals(1, executeUpdate(delete, params("id", 2L)));

        CompiledQuery remaining = CommonSql.compile(product, "SELECT id FROM " + QUALIFIED + " ORDER BY id ASC");
        assertEquals(List.of(1L, 3L), queryLongs(remaining, Map.of()));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0005")
    void executesCastsTimestampLiteralsBooleanNullAndEscapedLike() throws SQLException {
        CompiledQuery insert = CommonSql.compile(
                product,
                "INSERT INTO " + QUALIFIED + " (id, code, title, note, flag, made_at) VALUES (:id, :code, :title, :note, :flag, :madeAt)");
        executeUpdate(insert, params("id", 1L, "code", "42", "title", "t1", "note", null, "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));
        executeUpdate(insert, params("id", 2L, "code", "100%", "title", "t2", "note", "present", "flag", false, "madeAt", new NullParam(Types.TIMESTAMP)));
        executeUpdate(insert, params("id", 3L, "code", "100x", "title", "t3", "note", "present", "flag", false, "madeAt", new NullParam(Types.TIMESTAMP)));
        executeUpdate(insert, params("id", 4L, "code", "a_b", "title", "t4", "note", "present", "flag", false, "madeAt", new NullParam(Types.TIMESTAMP)));
        executeUpdate(insert, params("id", 5L, "code", "axb", "title", "t5", "note", "present", "flag", false, "madeAt", new NullParam(Types.TIMESTAMP)));

        CompiledQuery castBigint = CommonSql.compile(
                product,
                "SELECT CAST(code AS BIGINT) FROM " + QUALIFIED + " WHERE id = 1");
        assertEquals(List.of(42L), queryLongs(castBigint, Map.of()));

        CompiledQuery castVarchar = CommonSql.compile(
                product,
                "SELECT CAST(id AS VARCHAR(40)) FROM " + QUALIFIED + " WHERE id = 1");
        assertEquals(List.of("1"), queryColumn(castVarchar, Map.of(), rs -> rs.getString(1)));

        LocalDateTime expectedMs = LocalDateTime.of(2026, 1, 15, 10, 20, 30, 123_000_000);
        LocalDateTime expectedSec = LocalDateTime.of(2026, 1, 15, 10, 20, 30);

        CompiledQuery castTs = CommonSql.compile(product, "SELECT CAST(:ts AS TIMESTAMP)");
        assertEquals(List.of(expectedMs), queryColumn(castTs, params("ts", expectedMs), rs -> rs.getTimestamp(1).toLocalDateTime()));

        CompiledQuery tsLiterals = CommonSql.compile(
                product,
                "SELECT TIMESTAMP '2026-01-15 10:20:30', TIMESTAMP '2026-01-15 10:20:30.123'");
        List<List<LocalDateTime>> tsRows = queryColumn(
                tsLiterals,
                Map.of(),
                rs -> List.of(rs.getTimestamp(1).toLocalDateTime(), rs.getTimestamp(2).toLocalDateTime()));
        assertEquals(List.of(List.of(expectedSec, expectedMs)), tsRows);

        CompiledQuery likeQuery = CommonSql.compile(
                product,
                "SELECT code FROM " + QUALIFIED + " WHERE code LIKE :pat ESCAPE '!' ORDER BY id ASC");
        assertEquals(List.of("100%"), queryColumn(likeQuery, params("pat", "100!%"), rs -> rs.getString(1)));
        assertEquals(List.of("a_b"), queryColumn(likeQuery, params("pat", "a!_b"), rs -> rs.getString(1)));

        CompiledQuery nullAndBool = CommonSql.compile(
                product,
                "SELECT id FROM " + QUALIFIED + " WHERE note IS NULL AND flag = TRUE");
        assertEquals(List.of(1L), queryLongs(nullAndBool, Map.of()));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0005")
    void computesOctetLengthSubstringPositionAndHandlesBindOrderInversion() throws SQLException {
        CompiledQuery insert = CommonSql.compile(
                product,
                "INSERT INTO " + QUALIFIED + " (id, code, title, note, flag, made_at) VALUES (:id, :code, :title, :note, :flag, :madeAt)");
        executeUpdate(insert, params("id", 1L, "code", UTF8_SAMPLE, "title", UTF8_SAMPLE, "note", null, "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));
        executeUpdate(insert, params("id", 2L, "code", "bmp", "title", "가나다라", "note", null, "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));
        executeUpdate(insert, params("id", 3L, "code", "가😀나", "title", "가😀나", "note", null, "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));

        CompiledQuery octetLiteral = CommonSql.compile(product, "SELECT OCTET_LENGTH('" + UTF8_SAMPLE + "')");
        assertEquals(List.of(10L), queryLongs(octetLiteral, Map.of()));

        CompiledQuery octetColumns = CommonSql.compile(
                product,
                "SELECT OCTET_LENGTH(code), OCTET_LENGTH(title) FROM " + QUALIFIED + " WHERE id = 1");
        assertEquals(List.of(List.of(10L, 10L)), queryColumn(octetColumns, Map.of(), rs -> List.of(rs.getLong(1), rs.getLong(2))));

        CompiledQuery octetParam = CommonSql.compile(product, "SELECT OCTET_LENGTH(:val)");
        assertEquals(List.of(10L), queryLongs(octetParam, params("val", UTF8_SAMPLE)));
        assertNull(queryColumn(octetParam, params("val", null), rs -> {
            long value = rs.getLong(1);
            return rs.wasNull() ? null : value;
        }).getFirst());

        CompiledQuery bmpSubPos = CommonSql.compile(
                product,
                "SELECT SUBSTRING(title FROM 2 FOR 2), POSITION('다' IN title), POSITION('없' IN title) FROM " + QUALIFIED + " WHERE id = 2");
        assertEquals(
                List.of(List.of("나다", 3L, 0L)),
                queryColumn(bmpSubPos, Map.of(), rs -> List.of(rs.getString(1), rs.getLong(2), rs.getLong(3))));

        if (product.dialect().countsCodePoints()) {
            // All six server DBMSs count Unicode code points on textType(40), including SQL Server VARCHAR with UTF-8 collation.
            CompiledQuery codeSuppQuery = CommonSql.compile(
                    product,
                    "SELECT SUBSTRING(code FROM 3 FOR 1), POSITION('나' IN code) FROM " + QUALIFIED + " WHERE id = 3");
            assertEquals(
                    List.of(List.of("나", 3L)),
                    queryColumn(codeSuppQuery, Map.of(), rs -> List.of(rs.getString(1), rs.getLong(2))));
        } else {
            // H2 indexes Java UTF-16 code units: '가' (1), '😀' (2..3), '나' (4).
            CompiledQuery h2CodeSuppQuery = CommonSql.compile(
                    product,
                    "SELECT SUBSTRING(code FROM 4 FOR 1), POSITION('나' IN code) FROM " + QUALIFIED + " WHERE id = 3");
            assertEquals(
                    List.of(List.of("나", 4L)),
                    queryColumn(h2CodeSuppQuery, Map.of(), rs -> List.of(rs.getString(1), rs.getLong(2))));
        }

        if (product == DatabaseProduct.H2 || product == DatabaseProduct.SQLSERVER) {
            // H2 uses Java UTF-16 code units, and SQL Server NVARCHAR uses UTF-16 under non-_SC Latin1_General_100_BIN2_UTF8 collation.
            CompiledQuery utf16TitleSuppQuery = CommonSql.compile(
                    product,
                    "SELECT SUBSTRING(title FROM 4 FOR 1), POSITION('나' IN title) FROM " + QUALIFIED + " WHERE id = 3");
            assertEquals(
                    List.of(List.of("나", 4L)),
                    queryColumn(utf16TitleSuppQuery, Map.of(), rs -> List.of(rs.getString(1), rs.getLong(2))));
        } else {
            // PostgreSQL, Oracle, Db2, MariaDB, and MySQL count Unicode code points on personTextType(40).
            CompiledQuery titleSuppQuery = CommonSql.compile(
                    product,
                    "SELECT SUBSTRING(title FROM 3 FOR 1), POSITION('나' IN title) FROM " + QUALIFIED + " WHERE id = 3");
            assertEquals(
                    List.of(List.of("나", 3L)),
                    queryColumn(titleSuppQuery, Map.of(), rs -> List.of(rs.getString(1), rs.getLong(2))));
        }

        CompiledQuery posParam = CommonSql.compile(product, "SELECT POSITION(:sought IN :within)");
        assertEquals(List.of(3L), queryLongs(posParam, params("sought", "cd", "within", "abcdef")));
        assertEquals(List.of(0L), queryLongs(posParam, params("sought", "zz", "within", "abcdef")));

        for (long id = 4; id <= 5; id++) {
            executeUpdate(insert, params("id", id, "code", "row" + id, "title", "t" + id, "note", null, "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));
        }
        CompiledQuery paged = CommonSql.compile(
                product,
                "SELECT id FROM " + QUALIFIED + " ORDER BY id ASC OFFSET :off ROWS FETCH FIRST :lim ROWS ONLY");
        assertEquals(List.of(2L, 3L), queryLongs(paged, params("off", 1, "lim", 2)));
        assertEquals(List.of(4L, 5L), queryLongs(paged, params("off", 3, "lim", 2)));
    }

    @Test
    @VeridgerCase("CF-TC-INT-0005")
    void locksSingleTableRowWithForUpdateInsideTransaction() throws SQLException {
        CompiledQuery insert = CommonSql.compile(
                product,
                "INSERT INTO " + QUALIFIED + " (id, code, title, note, flag, made_at) VALUES (:id, :code, :title, :note, :flag, :madeAt)");
        executeUpdate(insert, params("id", 1L, "code", "lock_me", "title", "t", "note", null, "flag", true, "madeAt", new NullParam(Types.TIMESTAMP)));

        CompiledQuery locked = CommonSql.compile(
                product,
                "SELECT id FROM " + QUALIFIED + " WHERE id = :id FOR UPDATE");
        Throwable failure = null;
        SQLException cleanupFailure = null;
        try {
            connection.setAutoCommit(false);
            assertEquals(List.of(1L), queryLongs(locked, params("id", 1L)));
            connection.commit();
        } catch (Throwable thrown) {
            failure = thrown;
            throw thrown;
        } finally {
            try {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                    connection.setAutoCommit(true);
                }
            } catch (SQLException cleanup) {
                if (failure != null) {
                    failure.addSuppressed(cleanup);
                } else {
                    cleanupFailure = cleanup;
                }
            }
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }

    @FunctionalInterface
    private interface RowReader<T> {
        T read(ResultSet row) throws SQLException;
    }

    private int executeUpdate(CompiledQuery compiled, Map<String, @Nullable Object> values) throws SQLException {
        @Nullable Object[] bound = compiled.bind(values);
        try (PreparedStatement statement = connection.prepareStatement(compiled.sql())) {
            bindParameters(statement, bound);
            return statement.executeUpdate();
        }
    }

    private List<Long> queryLongs(CompiledQuery compiled, Map<String, @Nullable Object> values) throws SQLException {
        return queryColumn(compiled, values, rs -> rs.getLong(1));
    }

    private <T> List<T> queryColumn(CompiledQuery compiled, Map<String, @Nullable Object> values, RowReader<T> reader) throws SQLException {
        @Nullable Object[] bound = compiled.bind(values);
        List<T> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(compiled.sql())) {
            bindParameters(statement, bound);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(reader.read(resultSet));
                }
            }
        }
        return rows;
    }

    private record NullParam(int sqlType) {
    }

    private static void bindParameters(PreparedStatement statement, @Nullable Object[] bound) throws SQLException {
        for (int i = 0; i < bound.length; i++) {
            int index = i + 1;
            Object value = bound[i];
            if (value == null) {
                statement.setNull(index, Types.VARCHAR);
            } else if (value instanceof NullParam(int sqlType)) {
                statement.setNull(index, sqlType);
            } else if (value instanceof LocalDateTime ldt) {
                statement.setTimestamp(index, Timestamp.valueOf(ldt));
            } else {
                statement.setObject(index, value);
            }
        }
    }

    private static Map<String, @Nullable Object> params(@Nullable Object... keyValues) {
        Map<String, @Nullable Object> map = new HashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private static JdbcClient jdbc(Connection connection) {
        JdbcTemplate template = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        template.setExceptionTranslator(SqlErrors.translator(TestDatabase.pool()));
        return JdbcClient.create(template);
    }

    private static void ensureSchema(Connection connection) throws SQLException {
        DdlSyntax ddl = TestDatabase.product().ddl();
        Optional<String> create = ddl.createSchema(SCHEMA);
        if (create.isEmpty()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            boolean found;
            try (ResultSet rows = statement.executeQuery(ddl.schemaExistsQuery(SCHEMA))) {
                found = rows.next();
            }
            if (!found) {
                statement.execute(create.orElseThrow());
            }
        }
    }

    private static void drop(Connection connection, @Untainted String table) throws SQLException {
        if (!new SchemaMetadata(connection, SCHEMA).hasTable(table)) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE " + SCHEMA + "." + table + (TestDatabase.product() == DatabaseProduct.ORACLE ? " PURGE" : ""));
        }
    }

    private static String stored(DatabaseMetaData metadata, String name) throws SQLException {
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    private static Set<String> indexNames(Connection connection, String table) throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        String schema = stored(metadata, SCHEMA);
        String name = stored(metadata, table);
        Set<String> names = new HashSet<>();
        try (ResultSet rows = metadata.getIndexInfo(schemas ? connection.getCatalog() : schema, schemas ? schema : null, name, false, false)) {
            while (rows.next()) {
                String indexName = rows.getString("INDEX_NAME");
                if (indexName != null) {
                    names.add(indexName.toLowerCase(Locale.ROOT));
                }
            }
        }
        return names;
    }
}
