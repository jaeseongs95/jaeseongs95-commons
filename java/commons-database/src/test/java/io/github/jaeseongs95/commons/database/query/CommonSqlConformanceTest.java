// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.h2.jdbcx.JdbcDataSource;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.jdbc.core.dialect.JdbcArrayColumns;
import org.springframework.data.relational.core.dialect.LimitClause;
import org.springframework.data.relational.core.dialect.LockClause;
import org.springframework.data.relational.core.sql.LockOptions;
import org.springframework.data.relational.core.sql.render.SelectRenderContext;

import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Conformance and fail-closed security tests for {@link CommonSql} and {@link CompiledQuery}. */
@VeridgerKind("UNIT")
class CommonSqlConformanceTest {
    private static final SqlTarget CUSTOM_TARGET = new CustomEighthTarget();

    private static String expectedDummy(DatabaseProduct product) {
        return switch (product) {
            case ORACLE -> " FROM DUAL";
            case DB2 -> " FROM SYSIBM.SYSDUMMY1";
            case H2, POSTGRESQL, MARIADB, MYSQL, SQLSERVER -> "";
        };
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0027")
    @EnumSource
    void compilesPortableSelectDmlAndIndexStatementsAcrossAllSevenProducts(DatabaseProduct product) {
        String dummy = expectedDummy(product);
        assertEquals("SELECT 1" + dummy, CommonSql.compile(product, "SELECT 1").sql());

        CompiledQuery selectAll = CommonSql.compile(
                product,
                "SELECT DISTINCT a.id, b.label FROM s.tbl_a a INNER JOIN s.tbl_b b ON a.id = b.a_id LEFT JOIN s.tbl_c c ON b.id = c.b_id "
                        + "WHERE a.status = :status AND b.score >= 10 GROUP BY a.id, b.label HAVING COUNT(*) > 1 ORDER BY a.id ASC, b.label DESC");
        assertEquals(List.of("status"), selectAll.bindOrder());
        assertEquals(1, countPlaceholders(selectAll.sql()));
        assertTrue(selectAll.sql().startsWith("SELECT DISTINCT a.id, b.label FROM s.tbl_a a INNER JOIN s.tbl_b b ON a.id = b.a_id LEFT JOIN s.tbl_c c ON b.id = c.b_id"));
        assertTrue(selectAll.sql().contains("GROUP BY a.id, b.label HAVING COUNT(*) > 1 ORDER BY a.id ASC, b.label DESC"));

        CompiledQuery union = CommonSql.compile(
                product,
                "SELECT id FROM s.t1 WHERE id = :id UNION ALL SELECT id FROM s.t2 WHERE id = :id ORDER BY id ASC");
        assertEquals(List.of("id", "id"), union.bindOrder());
        assertEquals("SELECT id FROM s.t1 WHERE id = ? UNION ALL SELECT id FROM s.t2 WHERE id = ? ORDER BY id ASC", union.sql());

        CompiledQuery insert = CommonSql.compile(product, "INSERT INTO s.t1 (id, note) VALUES (:id, :note)");
        assertEquals("INSERT INTO s.t1 (id, note) VALUES (?, ?)", insert.sql());
        assertEquals(List.of("id", "note"), insert.bindOrder());

        CompiledQuery update = CommonSql.compile(product, "UPDATE s.t1 SET note = :note WHERE id = :id");
        assertEquals("UPDATE s.t1 SET note = ? WHERE id = ?", update.sql());
        assertEquals(List.of("note", "id"), update.bindOrder());

        CompiledQuery delete = CommonSql.compile(product, "DELETE FROM s.t1 WHERE id = :id");
        assertEquals("DELETE FROM s.t1 WHERE id = ?", delete.sql());
        assertEquals(List.of("id"), delete.bindOrder());

        boolean qualifiesIndex = product == DatabaseProduct.H2 || product == DatabaseProduct.ORACLE || product == DatabaseProduct.DB2;
        String expectedCreate = qualifiesIndex
                ? "CREATE UNIQUE INDEX s.ix_t1 ON s.t1 (a, b DESC)"
                : "CREATE UNIQUE INDEX ix_t1 ON s.t1 (a, b DESC)";
        assertEquals(expectedCreate, CommonSql.compile(product, "CREATE UNIQUE INDEX s.ix_t1 ON s.t1 (a ASC, b DESC)").sql());
        assertEquals(expectedCreate.replace("UNIQUE ", ""), CommonSql.compile(product, "CREATE INDEX ix_t1 ON s.t1 (a, b DESC)").sql());

        boolean dropOnTable = product == DatabaseProduct.MYSQL || product == DatabaseProduct.MARIADB || product == DatabaseProduct.SQLSERVER;
        assertEquals(dropOnTable ? "DROP INDEX ix_t1 ON s.t1" : "DROP INDEX s.ix_t1",
                CommonSql.compile(product, "DROP INDEX s.ix_t1 ON s.t1").sql());
        assertEquals(dropOnTable ? "DROP INDEX ix_t1 ON t1" : "DROP INDEX ix_t1",
                CommonSql.compile(product, "DROP INDEX ix_t1 ON t1").sql());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0870")
    @EnumSource
    void compilesNullsOrderingAndForUpdatePerProductCapability(DatabaseProduct product) {
        CompiledQuery nullsQuery = CommonSql.compile(product, "SELECT id, note FROM t ORDER BY note ASC NULLS FIRST, id DESC NULLS LAST");
        boolean supportsNulls = switch (product) {
            case H2, POSTGRESQL, ORACLE, DB2 -> true;
            case MARIADB, MYSQL, SQLSERVER -> false;
        };
        assertEquals(supportsNulls, product.dialect().supportsOrderByNullsOrdering());
        if (supportsNulls) {
            assertEquals("SELECT id, note FROM t ORDER BY note ASC NULLS FIRST, id DESC NULLS LAST", nullsQuery.sql());
        } else {
            assertEquals("SELECT id, note FROM t ORDER BY CASE WHEN note IS NULL THEN 0 ELSE 1 END, note ASC, CASE WHEN id IS NULL THEN 1 ELSE 0 END, id DESC", nullsQuery.sql());
        }

        CompiledQuery lockQuery = CommonSql.compile(product, "SELECT id FROM s.t WHERE id = :id FOR UPDATE");
        assertEquals(List.of("id"), lockQuery.bindOrder());
        String expectedLock = switch (product) {
            case SQLSERVER -> "SELECT id FROM s.t WITH (UPDLOCK, ROWLOCK) WHERE id = ?";
            case DB2 -> "SELECT id FROM s.t WHERE id = ? FOR UPDATE WITH RS USE AND KEEP EXCLUSIVE LOCKS";
            case H2, POSTGRESQL, ORACLE, MARIADB, MYSQL -> "SELECT id FROM s.t WHERE id = ? FOR UPDATE";
        };
        assertEquals(expectedLock, lockQuery.sql());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0871")
    @EnumSource
    void tracksExactBindOrderForPositionAndPaginationAcrossAllSevenProducts(DatabaseProduct product) {
        String dummy = expectedDummy(product);

        CompiledQuery position = CommonSql.compile(product, "SELECT POSITION(:sought IN :within)");
        String expectedPos = switch (product) {
            case ORACLE -> "SELECT INSTR(?, ?)" + dummy;
            case SQLSERVER -> "SELECT CHARINDEX("
                    + "CAST(CAST(? AS NVARCHAR(MAX)) COLLATE Latin1_General_100_BIN2_UTF8 AS VARCHAR(MAX)), "
                    + "CAST(CAST(? AS NVARCHAR(MAX)) COLLATE Latin1_General_100_BIN2_UTF8 AS VARCHAR(MAX)))" + dummy;
            case DB2 -> "SELECT POSITION(? IN ? USING CODEUNITS32)" + dummy;
            case H2, POSTGRESQL, MARIADB, MYSQL -> "SELECT POSITION(? IN ?)" + dummy;
        };
        List<String> expectedPosOrder = product == DatabaseProduct.ORACLE ? List.of("within", "sought") : List.of("sought", "within");
        assertEquals(expectedPos, position.sql());
        assertEquals(expectedPosOrder, position.bindOrder());

        CompiledQuery pagedNamed = CommonSql.compile(product, "SELECT id FROM t ORDER BY id ASC OFFSET :off ROWS FETCH FIRST :lim ROWS ONLY");
        boolean limitFirst = product == DatabaseProduct.MYSQL || product == DatabaseProduct.MARIADB;
        String expectedPaged = switch (product) {
            case MYSQL, MARIADB -> "SELECT id FROM t ORDER BY id ASC LIMIT ? OFFSET ?";
            case SQLSERVER -> "SELECT id FROM t ORDER BY id ASC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
            case H2, POSTGRESQL, ORACLE, DB2 -> "SELECT id FROM t ORDER BY id ASC OFFSET ? ROWS FETCH FIRST ? ROWS ONLY";
        };
        assertEquals(expectedPaged, pagedNamed.sql());
        assertEquals(limitFirst ? List.of("lim", "off") : List.of("off", "lim"), pagedNamed.bindOrder());

        CompiledQuery pagedLiteral = CommonSql.compile(product, "SELECT id FROM t ORDER BY id ASC OFFSET 5 ROWS FETCH FIRST 10 ROWS ONLY");
        String expectedLit = switch (product) {
            case MYSQL, MARIADB -> "SELECT id FROM t ORDER BY id ASC LIMIT 10 OFFSET 5";
            case SQLSERVER -> "SELECT id FROM t ORDER BY id ASC OFFSET 5 ROWS FETCH NEXT 10 ROWS ONLY";
            case H2, POSTGRESQL, ORACLE, DB2 -> "SELECT id FROM t ORDER BY id ASC OFFSET 5 ROWS FETCH FIRST 10 ROWS ONLY";
        };
        assertEquals(expectedLit, pagedLiteral.sql());
        assertEquals(List.of(), pagedLiteral.bindOrder());

        CompiledQuery offsetOnly = CommonSql.compile(product, "SELECT id FROM t ORDER BY id ASC OFFSET 5 ROWS");
        String expectedOffsetOnly = switch (product) {
            case MYSQL, MARIADB -> "SELECT id FROM t ORDER BY id ASC LIMIT 18446744073709551615 OFFSET 5";
            case H2, POSTGRESQL, ORACLE, DB2, SQLSERVER -> "SELECT id FROM t ORDER BY id ASC OFFSET 5 ROWS";
        };
        assertEquals(expectedOffsetOnly, offsetOnly.sql());
        assertEquals(List.of(), offsetOnly.bindOrder());

        CompiledQuery fetchOnly = CommonSql.compile(product, "SELECT id FROM t ORDER BY id ASC FETCH FIRST 10 ROWS ONLY");
        String expectedFetchOnly = switch (product) {
            case MYSQL, MARIADB -> "SELECT id FROM t ORDER BY id ASC LIMIT 10";
            case SQLSERVER -> "SELECT id FROM t ORDER BY id ASC OFFSET 0 ROWS FETCH NEXT 10 ROWS ONLY";
            case H2, POSTGRESQL, ORACLE, DB2 -> "SELECT id FROM t ORDER BY id ASC FETCH FIRST 10 ROWS ONLY";
        };
        assertEquals(expectedFetchOnly, fetchOnly.sql());
        assertEquals(List.of(), fetchOnly.bindOrder());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0872")
    void compilesAgainstCustomEighthSqlTargetWithoutDatabaseProductCoupling() {
        CompiledQuery scalar = CommonSql.compile(CUSTOM_TARGET, "SELECT 1, TRUE, FALSE, NULL");
        assertEquals("SELECT 1, Y_FLAG, N_FLAG, NULL FROM SYNTH_DUAL", scalar.sql());

        CompiledQuery pos = CommonSql.compile(CUSTOM_TARGET, "SELECT POSITION(:sought IN :within)");
        assertEquals("SELECT REVPOS(?|?) FROM SYNTH_DUAL", pos.sql());
        assertEquals(List.of("within", "sought"), pos.bindOrder());

        CompiledQuery paged = CommonSql.compile(CUSTOM_TARGET, "SELECT id FROM t ORDER BY id ASC NULLS FIRST OFFSET :off ROWS FETCH FIRST :lim ROWS ONLY");
        assertEquals("SELECT id FROM t ORDER BY CASE WHEN id IS NULL THEN 0 ELSE 1 END, id ASC TAKE ? SKIP ?", paged.sql());
        assertEquals(List.of("lim", "off"), paged.bindOrder());

        CompiledQuery locked = CommonSql.compile(CUSTOM_TARGET, "SELECT id FROM t WHERE id = :id FOR UPDATE");
        assertEquals("SELECT id FROM t LOCK_ROWS WHERE id = ?", locked.sql());

        CompiledQuery casts = CommonSql.compile(
                CUSTOM_TARGET,
                "SELECT CAST(1 AS BIGINT), CAST('x' AS VARCHAR(20)), CAST(:ts AS TIMESTAMP), TIMESTAMP '2026-01-15 10:20:30.123', "
                        + "DATE '2026-05-19', CAST(1 AS SMALLINT), CAST(2 AS INTEGER), CAST(3.5 AS DECIMAL(10, 2)), CAST(:ts AS DATE)");
        assertEquals("SELECT CAST(1 AS INT64_CUSTOM), CAST('x' AS STR_CUSTOM(20)), CAST(? AS DT_CUSTOM), TS_CUSTOM '2026-01-15 10:20:30.123', "
                + "DATE '2026-05-19', CAST(1 AS SMALLINT), CAST(2 AS INTEGER), CAST(3.5 AS DECIMAL(10, 2)), CAST(? AS DATE) FROM SYNTH_DUAL", casts.sql());
        assertEquals(List.of("ts", "ts"), casts.bindOrder());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0032")
    void compilesAnsiDateLiteralsAndNewCastTargetsAcrossAllSevenProducts() {
        for (DatabaseProduct product : DatabaseProduct.values()) {
            String dummy = expectedDummy(product);
            String expectedDateLit = product == DatabaseProduct.SQLSERVER
                    ? "CAST('2026-05-19' AS DATE)"
                    : "DATE '2026-05-19'";
            assertEquals(expectedDateLit, product.dialect().dateLiteral("2026-05-19"));

            String expectedSmallint = switch (product) {
                case ORACLE -> "NUMBER(5)";
                case MYSQL, MARIADB -> "SIGNED";
                case H2, POSTGRESQL, DB2, SQLSERVER -> "SMALLINT";
            };
            String expectedInteger = switch (product) {
                case ORACLE -> "NUMBER(10)";
                case SQLSERVER -> "INT";
                case MYSQL, MARIADB -> "SIGNED";
                case H2, POSTGRESQL, DB2 -> "INTEGER";
            };
            String expectedDecimal = product == DatabaseProduct.ORACLE ? "NUMBER(12, 3)" : "DECIMAL(12, 3)";
            String expectedCastDate = product == DatabaseProduct.ORACLE
                    ? "TRUNC(CAST(? AS DATE))"
                    : "CAST(? AS DATE)";

            assertEquals(expectedSmallint, product.dialect().castSmallintType());
            assertEquals(expectedInteger, product.dialect().castIntegerType());
            assertEquals(expectedDecimal, product.dialect().castDecimalType(12, 3));
            assertThrows(IllegalArgumentException.class, () -> product.dialect().castDecimalType(0, 0));
            assertThrows(IllegalArgumentException.class, () -> product.dialect().castDecimalType(4, -1));
            assertThrows(IllegalArgumentException.class, () -> product.dialect().castDecimalType(4, 5));

            CompiledQuery query = CommonSql.compile(
                    product,
                    "SELECT DATE '2026-05-19', CAST(1 AS SMALLINT), CAST(2 AS INTEGER), CAST(3.5 AS DECIMAL(12, 3)), CAST(:ts AS DATE)");
            assertEquals(
                    "SELECT " + expectedDateLit
                            + ", CAST(1 AS " + expectedSmallint + ")"
                            + ", CAST(2 AS " + expectedInteger + ")"
                            + ", CAST(3.5 AS " + expectedDecimal + ")"
                            + ", " + expectedCastDate
                            + dummy,
                    query.sql());
            assertEquals(List.of("ts"), query.bindOrder());
        }

        assertEquals("0001-01-01", SqlDialect.validateIsoDate("0001-01-01"));
        assertEquals("9999-12-31", SqlDialect.validateIsoDate("9999-12-31"));
        assertEquals("2024-02-29", SqlDialect.validateIsoDate("2024-02-29"));
        for (String bad : List.of("0000-01-01", "0000-02-29", "2026-02-29", "2026-13-01", "2026-04-31", "2026/05/19", "SECRET_DATE")) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> SqlDialect.validateIsoDate(bad));
            assertFalse(ex.getMessage().contains(bad), ex.getMessage());
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0873")
    @EnumSource
    void compilesPortableScalarFunctionsPredicatesAndCasts(DatabaseProduct product) {
        String dummy = expectedDummy(product);
        String expectedBigint = switch (product) {
            case ORACLE -> "NUMBER(19)";
            case MYSQL, MARIADB -> "SIGNED";
            case H2, POSTGRESQL, DB2, SQLSERVER -> "BIGINT";
        };
        String expectedVarchar = switch (product) {
            case ORACLE -> "VARCHAR2(40 CHAR)";
            case DB2 -> "VARCHAR(40 CODEUNITS32)";
            case MYSQL, MARIADB -> "CHAR(40)";
            case SQLSERVER -> "NVARCHAR(40)";
            case H2, POSTGRESQL -> "VARCHAR(40)";
        };
        String expectedTs = switch (product) {
            case MYSQL, MARIADB, SQLSERVER -> product == DatabaseProduct.SQLSERVER ? "DATETIME2(3)" : "DATETIME(3)";
            case H2, POSTGRESQL, ORACLE, DB2 -> "TIMESTAMP";
        };
        String expectedTsLit = product == DatabaseProduct.SQLSERVER
                ? "CAST('2026-01-15T10:20:30' AS DATETIME2(3))"
                : "TIMESTAMP '2026-01-15 10:20:30'";
        String expectedTsMsLit = product == DatabaseProduct.SQLSERVER
                ? "CAST('2026-01-15T10:20:30.123' AS DATETIME2(3))"
                : "TIMESTAMP '2026-01-15 10:20:30.123'";
        String boolTrue = switch (product) {
            case ORACLE, SQLSERVER -> "1";
            case H2, POSTGRESQL, DB2, MYSQL, MARIADB -> "TRUE";
        };
        String boolFalse = switch (product) {
            case ORACLE, SQLSERVER -> "0";
            case H2, POSTGRESQL, DB2, MYSQL, MARIADB -> "FALSE";
        };
        assertEquals(expectedBigint, product.dialect().castBigintType());
        assertEquals(expectedVarchar, product.dialect().castVarcharType(40));
        assertEquals(expectedTs, product.dialect().castTimestampType());
        assertEquals(expectedTsLit, product.dialect().timestampLiteral("2026-01-15 10:20:30"));
        assertEquals(expectedTsMsLit, product.dialect().timestampLiteral("2026-01-15 10:20:30.123"));
        assertThrows(IllegalArgumentException.class, () -> product.dialect().castVarcharType(0));
        assertThrows(IllegalArgumentException.class, () -> product.dialect().castVarcharType(-1));
        assertEquals(
                product == DatabaseProduct.ORACLE ? Optional.of("DUAL")
                        : product == DatabaseProduct.DB2 ? Optional.of("SYSIBM.SYSDUMMY1") : Optional.empty(),
                product.dialect().dummyFromTable());

        CompiledQuery casts = CommonSql.compile(
                product,
                "SELECT CAST(1 AS BIGINT), CAST('x' AS VARCHAR(40)), CAST(:ts AS TIMESTAMP), TIMESTAMP '2026-01-15 10:20:30', TIMESTAMP '2026-01-15 10:20:30.123', TRUE, FALSE, NULL");
        assertEquals(
                "SELECT CAST(1 AS " + expectedBigint + "), CAST('x' AS " + expectedVarchar + "), CAST(? AS " + expectedTs + "), "
                        + expectedTsLit + ", " + expectedTsMsLit + ", " + boolTrue + ", " + boolFalse + ", NULL" + dummy,
                casts.sql());
        assertEquals(List.of("ts"), casts.bindOrder());

        CompiledQuery funcs = CommonSql.compile(
                product,
                "SELECT COALESCE(a, 'x'), LOWER(a), UPPER(a), OCTET_LENGTH(a), SUBSTRING(a FROM 2 FOR 3), "
                        + "EXTRACT(YEAR FROM ts), EXTRACT(MONTH FROM ts), EXTRACT(DAY FROM ts), EXTRACT(HOUR FROM ts), EXTRACT(MINUTE FROM ts), "
                        + "CASE WHEN a IS NOT NULL THEN (1 + 2) * 3 / -1 ELSE 0 END FROM t "
                        + "WHERE (a LIKE :pat ESCAPE '!' OR a NOT LIKE 'z%' ESCAPE '!') "
                        + "AND b IN (1, 2) AND b NOT IN (3, 4) AND c BETWEEN 1 AND 5 AND c NOT BETWEEN 6 AND 9 AND d IS NULL");
        assertEquals(List.of("pat"), funcs.bindOrder());
        assertTrue(funcs.sql().contains("COALESCE(a, 'x'), LOWER(a), UPPER(a), "));
        assertTrue(funcs.sql().contains("CASE WHEN a IS NOT NULL THEN (1 + 2) * 3 / -1 ELSE 0 END"));
        assertTrue(funcs.sql().contains("LIKE ? ESCAPE '!'"));
        assertTrue(funcs.sql().contains("NOT LIKE 'z%' ESCAPE '!'"));
        assertTrue(funcs.sql().contains("b IN (1, 2) AND b NOT IN (3, 4)"));
        assertTrue(funcs.sql().contains("c BETWEEN 1 AND 5 AND c NOT BETWEEN 6 AND 9 AND d IS NULL"));

        String extractPrefix = product == DatabaseProduct.SQLSERVER ? "DATEPART(YEAR, ts)" : "EXTRACT(YEAR FROM ts)";
        assertTrue(funcs.sql().contains(extractPrefix), funcs.sql());
        String octetPrefix = switch (product) {
            case POSTGRESQL -> "OCTET_LENGTH(CAST(a AS TEXT))";
            case DB2 -> "OCTET_LENGTH(CAST(a AS VARCHAR(32672)))";
            case SQLSERVER -> "DATALENGTH(CAST(CAST(a AS NVARCHAR(MAX)) COLLATE Latin1_General_100_BIN2_UTF8 AS VARCHAR(MAX)))";
            case ORACLE -> "LENGTHB(a)";
            case H2, MARIADB, MYSQL -> "OCTET_LENGTH(a)";
        };
        assertTrue(funcs.sql().contains(octetPrefix), funcs.sql());
        String subPrefix = switch (product) {
            case ORACLE -> "SUBSTR(a, 2, 3)";
            case DB2 -> "SUBSTRING(a, 2, 3, CODEUNITS32)";
            case SQLSERVER -> "SUBSTRING(CAST(CAST(a AS NVARCHAR(MAX)) COLLATE Latin1_General_100_BIN2_UTF8 AS VARCHAR(MAX)), 2, 3)";
            case H2, POSTGRESQL, MARIADB, MYSQL -> "SUBSTRING(a FROM 2 FOR 3)";
        };
        assertTrue(funcs.sql().contains(subPrefix), funcs.sql());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0874")
    void compilesAdditionalLexerParserAndEmitterGrammarForms() {
        assertEquals("SELECT 3.14", CommonSql.compile(DatabaseProduct.H2, "SELECT 3.14").sql());
        assertEquals("SELECT 'it''s'", CommonSql.compile(DatabaseProduct.H2, "SELECT 'it''s'").sql());
        assertEquals("SELECT CAST(? AS TIMESTAMP)", CommonSql.compile(DatabaseProduct.H2, "SELECT CAST(:ts AS TIMESTAMP )").sql());

        assertEquals(
                "SELECT t.* FROM app.items t",
                CommonSql.compile(DatabaseProduct.H2, "SELECT t.* FROM app.items t").sql());
        assertEquals(
                "SELECT first.id FROM app.items first",
                CommonSql.compile(DatabaseProduct.H2, "SELECT first.id FROM app.items first").sql());
        assertEquals(
                "SELECT last.id FROM app.items last",
                CommonSql.compile(DatabaseProduct.H2, "SELECT last.id FROM app.items last").sql());
        assertEquals(
                "SELECT a FROM t1 INNER JOIN t2 ON t1.id = t2.id",
                CommonSql.compile(DatabaseProduct.H2, "SELECT a FROM t1 JOIN t2 ON t1.id = t2.id").sql());
        assertEquals(
                "SELECT a AS a FROM t ORDER BY a ASC NULLS FIRST",
                CommonSql.compile(DatabaseProduct.H2, "SELECT a AS a FROM t ORDER BY a NULLS FIRST").sql());

        CompiledQuery updateNoWhere = CommonSql.compile(DatabaseProduct.H2, "UPDATE app.items SET note = :note");
        assertEquals("UPDATE app.items SET note = ?", updateNoWhere.sql());
        assertEquals(List.of("note"), updateNoWhere.bindOrder());

        CompiledQuery deleteNoWhere = CommonSql.compile(DatabaseProduct.H2, "DELETE FROM app.items");
        assertEquals("DELETE FROM app.items", deleteNoWhere.sql());
        assertEquals(List.of(), deleteNoWhere.bindOrder());

        assertEquals(
                "SELECT SUM(x), MIN(x), MAX(x), AVG(x), COUNT(DISTINCT x) FROM t",
                CommonSql.compile(DatabaseProduct.H2, "SELECT SUM(x), MIN(x), MAX(x), AVG(x), COUNT(DISTINCT x) FROM t").sql());
        assertEquals(
                "SELECT id FROM t WHERE a < 1 AND b <= 2 AND c > 3 AND d >= 4 AND e <> 5",
                CommonSql.compile(DatabaseProduct.H2, "SELECT id FROM t WHERE a < 1 AND b <= 2 AND c > 3 AND d >= 4 AND e <> 5").sql());
        assertEquals(
                "SELECT CASE WHEN x = 1 THEN 10 END FROM t",
                CommonSql.compile(DatabaseProduct.H2, "SELECT CASE WHEN x = 1 THEN 10 END FROM t").sql());
        assertEquals(
                "SELECT id FROM t WHERE a LIKE '%x%' ESCAPE ''''",
                CommonSql.compile(DatabaseProduct.H2, "SELECT id FROM t WHERE a LIKE '%x%' ESCAPE ''''").sql());
        CompiledQuery schemaInsert = CommonSql.compile(DatabaseProduct.H2, "INSERT INTO app.items (id, note) VALUES (:id, :note)");
        assertEquals("INSERT INTO app.items (id, note) VALUES (?, ?)", schemaInsert.sql());
        assertEquals(List.of("id", "note"), schemaInsert.bindOrder());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0875")
    void bindsRepeatedAndNullParametersAndRejectsMissingOrExtraKeysWithoutEchoingNames() {
        CompiledQuery query = CommonSql.compile(DatabaseProduct.H2, "SELECT id FROM t WHERE a = :id OR b = :id OR c = :note");
        assertEquals(List.of("id", "id", "note"), query.bindOrder());

        Map<String, @Nullable Object> values = new HashMap<>();
        values.put("id", 7L);
        values.put("note", null);
        @Nullable Object[] bound = query.bind(values);
        assertArrayEquals(new @Nullable Object[] {7L, 7L, null}, bound);
        assertNull(bound[2]);

        Map<String, @Nullable Object> missing = new HashMap<>();
        missing.put("id", 7L);
        IllegalArgumentException missingEx = assertThrows(IllegalArgumentException.class, () -> query.bind(missing));
        assertFalse(missingEx.getMessage().contains("note"), missingEx.getMessage());

        Map<String, @Nullable Object> extra = new HashMap<>();
        extra.put("id", 7L);
        extra.put("note", "ok");
        extra.put("secretExtraKey", "boom");
        IllegalArgumentException extraEx = assertThrows(IllegalArgumentException.class, () -> query.bind(extra));
        assertFalse(extraEx.getMessage().contains("secretExtraKey"), extraEx.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0876")
    void connectedDialectDelegatesCompileToTargetProduct() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:commons_sql_connected_" + java.util.UUID.randomUUID());
        ds.setUser("sa");
        ds.setPassword("");

        ConnectedDialect dialect = new ConnectedDialect(ds);
        assertEquals(DatabaseProduct.H2.dialect().getClass(), dialect.dialect().getClass());
        assertEquals("VARCHAR(20)", dialect.columnTypes().varcharType(20));
        assertEquals("OCTET_LENGTH(x)", dialect.ddl().octetLength("x"));
        assertEquals(Optional.of("ALTER TABLE t ALTER COLUMN id RESTART WITH 5"), dialect.identityRestart("t", "id", 5));
        assertEquals(Optional.empty(), dialect.identityInsert("t", true));
        CompiledQuery compiled = dialect.compile("SELECT id FROM t WHERE id = :id ORDER BY id ASC OFFSET :off ROWS FETCH FIRST :lim ROWS ONLY");
        assertEquals("SELECT id FROM t WHERE id = ? ORDER BY id ASC OFFSET ? ROWS FETCH FIRST ? ROWS ONLY", compiled.sql());
        assertEquals(List.of("id", "off", "lim"), compiled.bindOrder());
        assertArrayEquals(new @Nullable Object[] {42L, 0, 10}, compiled.bind(Map.of("id", 42L, "off", 0, "lim", 10)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0028")
    void handlesLargeFlatLeftAssociativeChainsWithoutStackOverflow() {
        String addChain = "SELECT 1" + " + 1".repeat(20_000);
        CompiledQuery compiledAdd = CommonSql.compile(DatabaseProduct.H2, addChain);
        assertEquals(addChain, compiledAdd.sql());

        String mulChain = "SELECT 1" + " * 1".repeat(20_000);
        CompiledQuery compiledMul = CommonSql.compile(DatabaseProduct.H2, mulChain);
        assertEquals(mulChain, compiledMul.sql());

        String andChain = "SELECT id FROM t WHERE a = 1" + " AND a = 1".repeat(20_000);
        CompiledQuery compiledAnd = CommonSql.compile(DatabaseProduct.H2, andChain);
        assertEquals(andChain, compiledAnd.sql());

        String orChain = "SELECT id FROM t WHERE a = 1" + " OR a = 1".repeat(20_000);
        CompiledQuery compiledOr = CommonSql.compile(DatabaseProduct.H2, orChain);
        assertEquals(orChain, compiledOr.sql());

        String unionOrderChain = "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY x" + " + 1".repeat(20_000);
        assertThrows(IllegalArgumentException.class, () -> CommonSql.compile(DatabaseProduct.H2, unionOrderChain));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0877")
    void validatesIsoTimestampIncludingLeapDayAndRejectsYearZeroAndInvalidDates() {
        assertEquals("0001-01-01 00:00:00", SqlDialect.validateIsoTimestamp("0001-01-01 00:00:00"));
        assertEquals("9999-12-31 23:59:59.999", SqlDialect.validateIsoTimestamp("9999-12-31 23:59:59.999"));
        assertEquals("2024-02-29 23:59:59.999", SqlDialect.validateIsoTimestamp("2024-02-29 23:59:59.999"));
        assertEquals("2024-02-29 23:59:59", SqlDialect.validateIsoTimestamp("2024-02-29 23:59:59"));

        List<String> invalid = List.of(
                "0000-01-01 00:00:00",
                "0000-02-29 00:00:00.000",
                "2026-02-29 00:00:00",
                "2026-02-30 00:00:00",
                "2026-13-01 00:00:00",
                "2026-01-01 24:00:00",
                "2026-04-31 00:00:00",
                "2026-01-01T00:00:00",
                "2026-01-01 00:00:00.1",
                "SECRET_TOK");
        for (String bad : invalid) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> SqlDialect.validateIsoTimestamp(bad));
            assertFalse(ex.getMessage().contains(bad), ex.getMessage());
        }
    }

    private static int countPlaceholders(String sql) {
        int count = 0;
        for (int i = 0; i < sql.length(); i++) {
            if (sql.charAt(i) == '?') {
                count++;
            }
        }
        return count;
    }

    @NullMarked
    private static final class CustomEighthTarget implements SqlTarget {
        private final SqlDialect dialect = new CustomEighthDialect();
        private final ColumnTypes columnTypes = new CustomEighthColumnTypes();
        private final DdlSyntax ddl = new CustomEighthDdl();

        @Override
        public SqlDialect dialect() {
            return dialect;
        }

        @Override
        public ColumnTypes columnTypes() {
            return columnTypes;
        }

        @Override
        public DdlSyntax ddl() {
            return ddl;
        }
    }

    @NullMarked
    private static final class CustomEighthDialect implements SqlDialect {
        @Override
        public String sessionIdQuery() {
            return "SELECT 1";
        }

        @Override
        public String blockedSessionsQuery(long holder) {
            return "SELECT 1";
        }

        @Override
        public LimitClause limit() {
            return new LimitClause() {
                @Override
                public String getLimit(long limit) {
                    return "TAKE " + limit;
                }

                @Override
                public String getOffset(long offset) {
                    return "SKIP " + offset;
                }

                @Override
                public String getLimitOffset(long limit, long offset) {
                    return "TAKE " + limit + " SKIP " + offset;
                }

                @Override
                public Position getClausePosition() {
                    return Position.AFTER_ORDER_BY;
                }
            };
        }

        @Override
        public LockClause lock() {
            return new LockClause() {
                @Override
                public String getLock(LockOptions lockOptions) {
                    return "LOCK_ROWS";
                }

                @Override
                public Position getClausePosition() {
                    return Position.AFTER_FROM_TABLE;
                }
            };
        }

        @Override
        public JdbcArrayColumns getArraySupport() {
            return JdbcArrayColumns.unsupported();
        }

        @Override
        public SelectRenderContext getSelectContext() {
            return new SelectRenderContext() {
            };
        }

        @Override
        public @Untainted String castBigintType() {
            return "INT64_CUSTOM";
        }

        @Override
        public @Untainted String castVarcharType(int length) {
            if (length < 1) {
                throw new IllegalArgumentException("length must be positive");
            }
            return positiveIntType(length);
        }

        @Override
        public @Untainted String castTimestampType() {
            return "DT_CUSTOM";
        }

        @Override
        public @Untainted String timestampLiteral(@Untainted String isoTimestamp) {
            return "TS_CUSTOM '" + SqlDialect.validateIsoTimestamp(isoTimestamp) + "'";
        }

        @Override
        public void emitPagination(SqlFragmentSink sink, @Nullable Runnable emitOffset, @Nullable Runnable emitLimit) {
            if (emitLimit != null) {
                sink.text(" TAKE ");
                emitLimit.run();
            }
            if (emitOffset != null) {
                sink.text(" SKIP ");
                emitOffset.run();
            }
        }

        @Override
        public Optional<@Untainted String> fromTableLockHint() {
            return Optional.of("LOCK_ROWS");
        }

        @Override
        public Optional<@Untainted String> trailingRowLockClause() {
            return Optional.empty();
        }

        @Override
        public boolean supportsOrderByNullsOrdering() {
            return false;
        }

        @Override
        public Optional<@Untainted String> dummyFromTable() {
            return Optional.of("SYNTH_DUAL");
        }

        @Override
        public String encodingProbe() {
            return "SELECT 1, ? FROM SYNTH_DUAL WHERE ? IS NOT NULL";
        }

        @Override
        public boolean countsCodePoints() {
            return true;
        }

        @Override
        public String databaseTimeProbe() {
            return "SELECT LOCALTIMESTAMP";
        }
    }

    @NullMarked
    private static final class CustomEighthColumnTypes implements ColumnTypes {
        @Override
        public @Untainted String booleanType() {
            return "FLAG";
        }

        @Override
        public @Untainted String booleanLiteral(boolean value) {
            return value ? "Y_FLAG" : "N_FLAG";
        }

        @Override
        public @Untainted String timestampType() {
            return "DT_CUSTOM";
        }

        @Override
        public @Untainted String clobType() {
            return "LONG_CUSTOM";
        }

        @Override
        public @Untainted String varcharType(int length) {
            if (length < 1) {
                throw new IllegalArgumentException("length must be positive");
            }
            return positiveIntType(length);
        }

        @Override
        public @Untainted String blobType() {
            return "BLOB_CUSTOM";
        }

        @Override
        public @Untainted String identityClause() {
            return "AUTO_CUSTOM";
        }
    }

    private static final String DIGITS = "0123456789";

    private static @Untainted String positiveIntType(int length) {
        StringBuilder out = new StringBuilder("STR_CUSTOM(");
        String raw = Integer.toUnsignedString(length);
        for (int i = 0; i < raw.length(); i++) {
            out.append(DIGITS.charAt(raw.charAt(i) - '0'));
        }
        return out.append(')').toString();
    }

    @NullMarked
    private static final class CustomEighthDdl implements DdlSyntax {
        @Override
        public void emitPosition(SqlFragmentSink sink, Runnable emitSought, Runnable emitWithin) {
            sink.text("REVPOS(");
            emitWithin.run();
            sink.text("|");
            emitSought.run();
            sink.text(")");
        }

        @Override
        public boolean ddlCommitsImmediately() {
            return false;
        }

        @Override
        public @Untainted String checksQuery(@Untainted String schema) {
            return "SELECT 1 WHERE '" + schema + "' = ''";
        }

        @Override
        public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
            return Optional.empty();
        }
    }
}
