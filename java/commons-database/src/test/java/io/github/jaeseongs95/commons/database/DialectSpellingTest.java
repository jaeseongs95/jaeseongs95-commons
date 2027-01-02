// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/** Cases: each of the seven dialects writes its row limit, row offset, locking query, parts of a time, LIKE escaping and start-up probes in the product's own spelling. */
@VeridgerKind("UNIT")
class DialectSpellingTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0753")
    @CsvSource({
            "H2, FETCH FIRST :count ROWS ONLY",
            "POSTGRESQL, FETCH FIRST :count ROWS ONLY",
            "ORACLE, FETCH FIRST :count ROWS ONLY",
            "DB2, FETCH FIRST :count ROWS ONLY",
            "SQLSERVER, OFFSET 0 ROWS FETCH NEXT :count ROWS ONLY",
            // Changed requirement: MariaDB takes the same LIMIT as MySQL and as Spring Data's MariaDB dialect, for every version; one spelling per product.
            "MARIADB, LIMIT :count",
            "MYSQL, LIMIT :count"})
    void limitsTheRows(DatabaseProduct product, String limit) {
        assertEquals(limit, product.dialect().rowLimit(":count"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0754")
    @CsvSource({
            "H2, OFFSET :skip ROWS",
            "POSTGRESQL, OFFSET :skip ROWS",
            "ORACLE, OFFSET :skip ROWS",
            "DB2, OFFSET :skip ROWS",
            "SQLSERVER, OFFSET :skip ROWS",
            "MARIADB, 'LIMIT :skip, 18446744073709551615'",
            "MYSQL, 'LIMIT :skip, 18446744073709551615'"})
    void skipsRows(DatabaseProduct product, String offset) {
        assertEquals(offset, product.dialect().rowOffset(":skip"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0755")
    @CsvSource({
            "H2, OFFSET 3 ROWS FETCH FIRST 7 ROWS ONLY",
            "POSTGRESQL, OFFSET 3 ROWS FETCH FIRST 7 ROWS ONLY",
            "ORACLE, OFFSET 3 ROWS FETCH FIRST 7 ROWS ONLY",
            "DB2, OFFSET 3 ROWS FETCH FIRST 7 ROWS ONLY",
            "SQLSERVER, OFFSET 3 ROWS FETCH NEXT 7 ROWS ONLY",
            "MARIADB, LIMIT 7 OFFSET 3",
            "MYSQL, LIMIT 7 OFFSET 3"})
    void limitsAndSkipsInTheOrderOfTheProduct(DatabaseProduct product, String clause) {
        assertEquals(clause, product.dialect().limit().getLimitOffset(7, 3));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0756")
    @EnumSource
    void theClauseOfDerivedQueriesIsTheOneOfHandWrittenSql(DatabaseProduct product) {
        SqlDialect dialect = product.dialect();
        assertEquals(dialect.rowLimit("7"), dialect.limit().getLimit(7));
        assertEquals(dialect.rowOffset("3"), dialect.limit().getOffset(3));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0757")
    void everyProductHasADialectOfItsOwn() {
        assertEquals(DatabaseProduct.values().length, Arrays.stream(DatabaseProduct.values()).map(DatabaseProduct::dialect).distinct().count());
    }

    private static String locked(DatabaseProduct product) {
        return product.dialect().lockedSelect("revision", "app.item", "WHERE id = ? ORDER BY id");
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0758")
    @EnumSource(names = {"H2", "POSTGRESQL", "ORACLE", "MARIADB", "MYSQL"})
    void theLockStandsAtTheEndOfTheQuery(DatabaseProduct product) {
        assertEquals("SELECT revision FROM app.item WHERE id = ? ORDER BY id FOR UPDATE", locked(product));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0759")
    @EnumSource(names = "SQLSERVER")
    void sqlServerTakesTheLockAsAHintOfTheTable(DatabaseProduct product) {
        assertEquals("SELECT revision FROM app.item WITH (UPDLOCK, ROWLOCK) WHERE id = ? ORDER BY id", locked(product));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0760")
    @EnumSource(names = "DB2")
    void db2IsToldToKeepTheLock(DatabaseProduct product) {
        assertEquals("SELECT revision FROM app.item WHERE id = ? ORDER BY id FOR UPDATE WITH RS USE AND KEEP EXCLUSIVE LOCKS", locked(product));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0761")
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "SQLSERVER")
    void takesAPartOfATimeWithExtract(DatabaseProduct product) {
        for (SqlDialect.TimeField field : SqlDialect.TimeField.values()) {
            assertEquals("EXTRACT(" + field.name() + " FROM at)", product.dialect().timeField(field, "at"));
        }
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0762")
    @CsvSource({
            "YEAR, 'DATEPART(YEAR, at)'",
            "MONTH, 'DATEPART(MONTH, at)'",
            "DAY, 'DATEPART(DAY, at)'",
            "HOUR, 'DATEPART(HOUR, at)'",
            "MINUTE, 'DATEPART(MINUTE, at)'"})
    void takesAPartOfATimeWithDatepartOnSqlServer(SqlDialect.TimeField field, String expression) {
        assertEquals(expression, DatabaseProduct.SQLSERVER.dialect().timeField(field, "at"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0763")
    void asksDb2ForThePageSizeOfTheDatabase() {
        assertEquals(Optional.of("SELECT PAGESIZE FROM SYSCAT.TABLESPACES WHERE TBSPACE = 'SYSCATSPACE'"), DatabaseProduct.DB2.dialect().pageSizeProbe());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0764")
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = "DB2")
    void asksNoOtherProductForAPageSize(DatabaseProduct product) {
        assertEquals(Optional.empty(), product.dialect().pageSizeProbe());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0765")
    @CsvSource(delimiter = '|', value = {
            "H2         | SELECT CHAR_LENGTH(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))",
            "POSTGRESQL | SELECT CHAR_LENGTH(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))",
            "ORACLE     | SELECT LENGTH(CAST(? AS VARCHAR2(40))), CAST(? AS VARCHAR2(40)) FROM DUAL",
            "DB2        | SELECT CHARACTER_LENGTH(CAST(? AS VARCHAR(40)) USING CODEUNITS32), CAST(? AS VARCHAR(40)) FROM SYSIBM.SYSDUMMY1",
            "SQLSERVER  | SELECT LEN(CAST(? AS VARCHAR(40))), CAST(? AS VARCHAR(40))",
            "MARIADB    | SELECT CHAR_LENGTH(CAST(? AS CHAR(40))), CAST(? AS CHAR(40))",
            "MYSQL      | SELECT CHAR_LENGTH(CAST(? AS CHAR(40))), CAST(? AS CHAR(40))"})
    void probesTheEncodingWithTheCharacterCountOfTheProduct(DatabaseProduct product, String query) {
        assertEquals(query, product.dialect().encodingProbe());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0766")
    @EnumSource
    void theEncodingProbeTakesTheTextTwiceForTheCountAndForTheValue(DatabaseProduct product) {
        assertEquals(2, product.dialect().encodingProbe().chars().filter(c -> c == '?').count());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0767")
    @EnumSource
    void judgesTheCountOfCodePointsOnEveryProductButH2(DatabaseProduct product) {
        assertEquals(product != DatabaseProduct.H2, product.dialect().countsCodePoints());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0768")
    @CsvSource(delimiter = '|', value = {
            "H2         | SELECT LOCALTIMESTAMP",
            "POSTGRESQL | SELECT CAST(STATEMENT_TIMESTAMP() AS TIMESTAMP)",
            "ORACLE     | SELECT CAST(SYSTIMESTAMP AS TIMESTAMP) FROM DUAL",
            "MARIADB    | SELECT LOCALTIMESTAMP",
            "MYSQL      | SELECT LOCALTIMESTAMP",
            "DB2        | SELECT CURRENT TIMESTAMP FROM SYSIBM.SYSDUMMY1",
            "SQLSERVER  | SELECT SYSDATETIME()"})
    void asksTheDatabaseForItsOwnTime(DatabaseProduct product, String query) {
        assertEquals(query, product.dialect().databaseTimeProbe());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0264")
    @EnumSource(DatabaseProduct.class)
    void aRefusedTextIsADataException(DatabaseProduct product) {
        assertTrue(product.dialect().refusesText("22021", 0));
        assertFalse(product.dialect().refusesText("42601", 0));
        assertEquals(product == DatabaseProduct.MYSQL || product == DatabaseProduct.MARIADB, product.dialect().refusesText("HY000", 1366));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0265")
    @EnumSource(DatabaseProduct.class)
    void aRowLimitIsCheckedForItsShapeAndItsOrder(DatabaseProduct product) {
        for (String parameter : new String[] {"?", ":limit", ":pageSize_2", "10", "999999999"}) {
            assertEquals("SELECT a FROM t ORDER BY a " + product.dialect().rowLimit(parameter), product.dialect().applyLimit("SELECT a FROM t ORDER BY a", parameter));
        }
        for (String parameter : new String[] {"", " ", "0", "-1", "1000000000", "1; DROP TABLE t", ":", "??", "a"}) {
            assertThrows(IllegalArgumentException.class, () -> product.dialect().applyLimit("SELECT a FROM t ORDER BY a", parameter), parameter);
        }
        for (String query : new String[] {"SELECT a FROM t", "SELECT a FROM (SELECT a FROM t ORDER BY a) s", "SELECT 'ORDER BY' FROM t", "SELECT a FROM t -- ORDER BY a",
                "SELECT a FROM t /* ORDER BY a */", "SELECT ROW_NUMBER() OVER (ORDER BY a) AS n FROM t", "SELECT a FROM t WHERE a = 'it''s ORDER BY'"}) {
            assertThrows(IllegalArgumentException.class, () -> product.dialect().applyLimit(query, "1"), query);
            assertDoesNotThrow(() -> product.dialect().applyLimit(query + "\nORDER BY id", "1"), query);
        }
    }

    // TODO-CASE a limit of any rows adds an ORDER BY only for the product whose limit needs one, and only where the query has none
    @ParameterizedTest
    @EnumSource
    void aLimitOfAnyRowsIsAddedWithoutAskingForAnOrder(DatabaseProduct product) {
        SqlDialect dialect = product.dialect();
        String order = product == DatabaseProduct.SQLSERVER ? " ORDER BY (SELECT NULL)" : "";
        assertEquals("SELECT a FROM t" + order + " " + dialect.rowLimit("?"), dialect.anyRowsLimit("SELECT a FROM t", "?"));
        assertEquals("SELECT a FROM (SELECT a FROM t ORDER BY a) s" + order + " " + dialect.rowLimit("?"), dialect.anyRowsLimit("SELECT a FROM (SELECT a FROM t ORDER BY a) s", "?"));
        assertEquals("SELECT a FROM t ORDER BY a " + dialect.rowLimit(":n"), dialect.anyRowsLimit("SELECT a FROM t ORDER BY a", ":n"));
        assertThrows(IllegalArgumentException.class, () -> dialect.anyRowsLimit("SELECT a FROM t", "a"));
    }

    // TODO-CASE an ORDER BY written right against a closing parenthesis is the order of the query
    @ParameterizedTest
    @EnumSource
    void anOrderByRightAfterAParenthesisIsSeen(DatabaseProduct product) {
        SqlDialect dialect = product.dialect();
        String query = "SELECT a FROM t WHERE a IN(1)ORDER BY a";
        assertEquals(query + " " + dialect.rowLimit("1"), dialect.applyLimit(query, "1"));
        assertEquals(query + " " + dialect.rowLimit("1"), dialect.anyRowsLimit(query, "1"));
    }

    // TODO-CASE only PostgreSQL has a statement that refreshes a table's statistics
    @ParameterizedTest
    @EnumSource
    void theStatisticsStatementIsPostgresOnly(DatabaseProduct product) {
        Optional<String> expected = product == DatabaseProduct.POSTGRESQL ? Optional.of("ANALYZE app.item") : Optional.empty();
        assertEquals(expected, product.dialect().statisticsRefresh("app.item"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0769")
    @EnumSource(names = {"MARIADB", "MYSQL"})
    void asksTheSchemaCharacterSetOnMariaDbAndMySql(DatabaseProduct product) {
        // Third column: the database's own verdict, with the case of both names folded first (LOWER), so the code compares no name.
        String query = "SELECT DEFAULT_CHARACTER_SET_NAME, @@character_set_server, "
                + "CASE WHEN LOWER(DEFAULT_CHARACTER_SET_NAME) = 'utf8mb4' AND LOWER(@@character_set_server) = 'utf8mb4' THEN 1 ELSE 0 END "
                + "FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = DATABASE()";
        assertEquals(Optional.of(query), product.dialect().schemaCharsetProbe());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0770")
    @EnumSource(mode = EnumSource.Mode.EXCLUDE, names = {"MARIADB", "MYSQL"})
    void asksNoSchemaCharacterSetElsewhere(DatabaseProduct product) {
        assertEquals(Optional.empty(), product.dialect().schemaCharsetProbe());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0771")
    @EnumSource
    void rowLimitOffsetRejectsPositionalPlaceholdersOnEveryProduct(DatabaseProduct product) {
        SqlDialect dialect = product.dialect();
        assertThrows(IllegalArgumentException.class, () -> dialect.rowLimitOffset("?", ":offset"));
        assertThrows(IllegalArgumentException.class, () -> dialect.rowLimitOffset(":limit", "?"));
        assertThrows(IllegalArgumentException.class, () -> dialect.rowLimitOffset("?", "?"));
        assertThrows(IllegalArgumentException.class, () -> dialect.rowLimitOffset(" ? ", "0"));
    }
}
