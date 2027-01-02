// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Fail-closed security tests for {@link CommonSql}. */
@VeridgerKind("SEC")
class CommonSqlSecurityTest {
    private static final List<String> REJECTED_SQL = List.of(
            "",
            "   \t\r\n  ",
            "SELECT 1; SELECT SECRET_TOK FROM t",
            "SELECT SECRET_TOK FROM t WHERE id = ?",
            "SELECT 1 -- SECRET_TOK",
            "SELECT /* SECRET_TOK */ 1",
            "SELECT 1 */ SECRET_TOK",
            "SELECT 1 # SECRET_TOK",
            "SELECT `SECRET_TOK` FROM t",
            "SELECT [SECRET_TOK] FROM t",
            "SELECT \"SECRET_TOK\" FROM t",
            "SELECT SYS_NC00004$ FROM t",
            "SELECT a \\ b FROM t",
            "SELECT a ! b FROM t",
            "SELECT a & b FROM t",
            "SELECT a | b FROM t",
            "SELECT a ^ b FROM t",
            "SELECT ~SECRET_TOK FROM t",
            "SELECT a % b FROM t",
            "SELECT @SECRET_TOK FROM t",
            "SELECT '\0SECRET_TOK' FROM t",
            "SELECT 'a\\b' FROM t",
            "SELECT 'it\\'s' FROM t",
            "SELECT id FROM t ORDER BY id LIMIT 10",
            "SELECT id FROM t WHERE ROWNUM <= 10",
            "SELECT NVL(SECRET_TOK, 'x') FROM t",
            "SELECT IFNULL(SECRET_TOK, 'x') FROM t",
            "SELECT CONCAT(SECRET_TOK, 'x') FROM t",
            "SELECT LEN(SECRET_TOK) FROM t",
            "SELECT NOW() FROM t",
            "SELECT GETDATE() FROM t",
            "SELECT CAST(SECRET_TOK AS BOOLEAN) FROM t",
            "SELECT CAST('2026-01-01 00:00:00' AS TIMESTAMP) FROM t",
            "SELECT CAST(SECRET_TOK AS VARCHAR(0)) FROM t",
            "SELECT CAST(SECRET_TOK AS FLOAT) FROM t",
            "SELECT DATE '0000-01-01' FROM t",
            "SELECT DATE '2026-02-29' FROM t",
            "SELECT DATE '2026-01-01' + 1 FROM t",
            "SELECT -DATE '2026-01-01' FROM t",
            "SELECT CAST('2026-01-01' AS DATE) FROM t",
            "SELECT CAST(LOWER(x) AS DATE) FROM t",
            "SELECT CAST(COALESCE('2026-01-01', x) AS DATE) FROM t",
            "SELECT CAST(1 AS DECIMAL(0, 0)) FROM t",
            "SELECT CAST(1 AS DECIMAL(4, 5)) FROM t",
            "SELECT TIMESTAMP '2026-02-30 00:00:00' FROM t",
            "SELECT TIMESTAMP '2026-13-01 00:00:00' FROM t",
            "SELECT TIMESTAMP '2026-01-01 24:00:00' FROM t",
            "SELECT id FROM t WHERE a LIKE 's3cr3t'",
            "SELECT id FROM t WHERE a LIKE 's3cr3t' ESCAPE '\\'",
            "SELECT id FROM t WHERE a LIKE 's3cr3t' ESCAPE '!!'",
            "SELECT id FROM t WHERE a LIKE 's3cr3t' ESCAPE ''",
            "SELECT id FROM t WHERE a = ''",
            "SELECT id FROM t WHERE a <> ''",
            "SELECT 'a' + 1 FROM t",
            "SELECT -'a' FROM t",
            "SELECT TRUE + 1 FROM t",
            "SELECT DISTINCT a FROM t ORDER BY a ASC NULLS FIRST",
            "SELECT a FROM t UNION ALL SELECT a FROM u ORDER BY a ASC NULLS FIRST",
            "SELECT b AS a FROM t ORDER BY a ASC NULLS FIRST",
            "SELECT a + 1 AS total FROM t ORDER BY total ASC NULLS LAST",
            "SELECT a FROM t ORDER BY a + 1 ASC NULLS FIRST",
            "SELECT DISTINCT a FROM t FOR UPDATE",
            "SELECT a FROM t INNER JOIN u ON t.id = u.id FOR UPDATE",
            "SELECT a, COUNT(*) FROM t GROUP BY a FOR UPDATE",
            "SELECT a, COUNT(*) FROM t GROUP BY a HAVING COUNT(*) > 1 FOR UPDATE",
            "SELECT a FROM t ORDER BY a OFFSET 0 ROWS FETCH FIRST 1 ROWS ONLY FOR UPDATE",
            "SELECT a FROM t UNION ALL SELECT a FROM u FOR UPDATE",
            "SELECT a FROM t OFFSET 0 ROWS FETCH FIRST 1 ROWS ONLY",
            "SELECT a FROM t UNION SELECT a FROM u",
            "SELECT a FROM t UNION ALL SELECT a FROM u ORDER BY t.a",
            "SELECT a FROM t UNION ALL SELECT 1",
            "SELECT a FROM t WHERE id IN (SELECT SECRET_TOK FROM u)",
            "SELECT a FROM t WHERE id IN ()",
            "SELECT COALESCE(SECRET_TOK) FROM t",
            "SELECT SUBSTRING(SECRET_TOK FROM 0 FOR 1) FROM t",
            "SELECT SUBSTRING(SECRET_TOK FROM 1 FOR -1) FROM t",
            "SELECT SUM(*) FROM t",
            "SELECT COUNT(DISTINCT *) FROM t",
            "CREATE INDEX s1.ix_SECRET_TOK ON s2.t (a)",
            "CREATE INDEX s1.ix_SECRET_TOK ON t (a)",
            "DROP INDEX ix_SECRET_TOK",
            "CREATE INDEX ix_bad ON t (SYS_NC00004$)",
            "SELECT 3.",
            "SELECT 3.1.4",
            "SELECT 3abc",
            "SELECT 'a\u0001b' FROM t",
            "SELECT 'unterminated_SECRET_TOK",
            "SELECT :",
            "SELECT :1",
            "SELECT 가",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY a.x + 1",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY -a.x",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY COALESCE(a.x, 0)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY LOWER(a.x)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY UPPER(a.x)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY OCTET_LENGTH(a.x)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY SUBSTRING(a.x FROM 1 FOR 1)",
            "SELECT DISTINCT 1",
            "SELECT EXTRACT(HOUR FROM DATE '2026-05-19') FROM t",
            "SELECT EXTRACT(MINUTE FROM DATE '2026-05-19') FROM t",
            "SELECT EXTRACT(HOUR FROM CAST(ts AS DATE)) FROM t",
            "SELECT EXTRACT(HOUR FROM COALESCE(DATE '2026-05-19', ts)) FROM t",
            "SELECT EXTRACT(HOUR FROM (DATE '2026-05-19')) FROM t",
            "SELECT EXTRACT(MINUTE FROM CASE WHEN id = 1 THEN ts ELSE DATE '2026-05-19' END) FROM t",
            "SELECT second FROM t",
            "SELECT value FROM t",
            "SELECT key FROM t",
            "SELECT limit FROM t",
            "SELECT mode FROM t",
            "SELECT size FROM t",
            "SELECT table FROM t",
            "SELECT window FROM t",
            "SELECT qualify FROM t",
            "SELECT minus FROM t",
            "SELECT interval FROM t",
            "SELECT array FROM t",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY POSITION('a' IN a.x)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY EXTRACT(YEAR FROM a.x)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CAST(a.x AS BIGINT)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN a.x = 1 THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x = 1 THEN a.x ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x = 1 THEN 1 ELSE a.x END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY (a.x)",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN a.x = 1 AND y = 2 THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x = 1 OR a.x = 2 THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN NOT a.x = 1 THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN a.x IS NULL THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN a.x IN (1, 2) THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x IN (a.x, 2) THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN a.x BETWEEN 1 AND 2 THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x BETWEEN a.x AND 2 THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x BETWEEN 1 AND a.x THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN a.x LIKE 'p' ESCAPE '!' THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN x LIKE a.x ESCAPE '!' THEN 1 ELSE 0 END",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY CASE WHEN (a.x = 1) THEN 1 ELSE 0 END",
            "SELECT 1 UNION ALL SELECT a FROM t",
            "SELECT 1 WHERE 1 = 1",
            "SELECT 1 GROUP BY a",
            "SELECT 1 HAVING COUNT(*) > 0",
            "SELECT 1 ORDER BY 1",
            "SELECT 1 OFFSET 0 ROWS",
            "SELECT 1 FETCH FIRST 1 ROWS ONLY",
            "SELECT 1 FOR UPDATE",
            "SELECT *",
            "SELECT t.*",
            "INSERT INTO t (a, b) VALUES (1)",
            "SELECT CASE END",
            "SELECT SUBSTRING(SECRET_TOK FROM -1 FOR 1) FROM t",
            "SELECT SUBSTRING(SECRET_TOK FROM 1 FOR 0) FROM t",
            "SELECT SUBSTRING(SECRET_TOK FROM 1 FOR -2) FROM t",
            "SELECT EXTRACT(SECOND FROM ts) FROM t",
            "SELECT CAST(SECRET_TOK AS VARCHAR(99999999999999999999)) FROM t",
            "SELECT CAST(SECRET_TOK AS VARCHAR(2147483648)) FROM t",
            "SELECT x FROM t ORDER BY x NULLS",
            "SELECT x FROM t ORDER BY x OFFSET 1",
            "SELECT x FROM t ORDER BY x FETCH 1 ROWS ONLY",
            "SELECT x FROM t ORDER BY x FETCH FIRST 1",
            "SELECT x FROM t ORDER BY x FETCH FIRST 1 ROWS",
            "SELECT x FROM t FOR",
            "SELECT x FROM t WHERE NOT 1",
            "SELECT x FROM t WHERE x IS TRUE",
            "WHERE 1 = 1",
            "SELECT x FROM t WHERE a NOT = 1",
            "UPDATE t a SET x = 1",
            "DELETE FROM t a WHERE x = 1",
            "SELECT COUNT(*) FROM t FOR UPDATE",
            "SELECT a FROM t ORDER BY COUNT(*) FOR UPDATE",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY x + 1",
            "SELECT x FROM a UNION ALL SELECT x FROM b ORDER BY (x)",
            "SELECT x, y FROM a UNION ALL SELECT x FROM b",
            "SELECT a FROM t ORDER BY a FETCH FIRST 0 ROWS ONLY",
            "SELECT only FROM t",
            "SELECT rows FROM t",
            "SELECT a.note AS note FROM t a INNER JOIN u b ON a.id = b.id ORDER BY note ASC NULLS FIRST",
            "SELECT id FROM t WHERE a > ''",
            "SELECT id FROM t WHERE a NOT IN ('', 'x')",
            "SELECT id FROM t WHERE a BETWEEN '' AND 'z'",
            "SELECT id FROM t WHERE a LIKE '' ESCAPE '!'",
            "SELECT OCTET_LENGTH('') FROM t",
            "INSERT INTO t (a) VALUES ('')",
            "UPDATE t SET a = ''",
            "SELECT SYSDATE",
            "SELECT SYSTIMESTAMP",
            "SELECT CURRENT_TIMESTAMP",
            "SELECT col",
            "SELECT ROWID FROM t",
            "SELECT a FROM t GROUP BY ROWNUM",
            "SELECT a AS ROWNUM FROM t",
            "SELECT SUBSTRING(SECRET_TOK FROM '0' FOR 1) FROM t",
            "SELECT SUBSTRING(SECRET_TOK FROM TRUE FOR 1) FROM t",
            "SELECT CAST(COALESCE('2026-01-01', x) AS TIMESTAMP) FROM t",
            "SELECT CAST(COALESCE(x, '2026-01-01') AS TIMESTAMP) FROM t",
            "SELECT CAST(LOWER(x) AS TIMESTAMP) FROM t",
            "SELECT CAST(CAST(x AS VARCHAR(20)) AS TIMESTAMP) FROM t",
            "SELECT TIMESTAMP '0000-01-01 00:00:00' FROM t",
            "SELECT TIMESTAMP '0000-02-29 00:00:00.000' FROM t",
            "SELECT :secParam FROM t; SELECT 1");

    @Test
    @VeridgerCase("CF-TC-SEC-0021")
    void rejectsDisallowedSqlAndExcessiveNestingWithoutEchoingRawInput() {
        for (String rejectedSql : REJECTED_SQL) {
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> CommonSql.compile(DatabaseProduct.H2, rejectedSql));
            String message = ex.getMessage();
            assertFalse(message.contains("SECRET_TOK"), message);
            assertFalse(message.contains("s3cr3t"), message);
            assertFalse(message.contains(":secParam"), message);
            assertFalse(message.contains("SYS_NC00004$"), message);
            assertFalse(message.contains("2026-02-30"), message);
            assertFalse(message.contains("2026-13-01"), message);
            assertFalse(message.contains("2026-01-01 24:00:00"), message);
            assertFalse(message.contains("3abc"), message);
            assertFalse(message.contains("3.1.4"), message);
            assertFalse(message.contains("unterminated_"), message);
            assertFalse(message.contains("99999999999999999999"), message);
            assertFalse(message.contains("2147483648"), message);
            assertFalse(message.contains("가"), message);
        }

        IllegalArgumentException paramEx = assertThrows(
                IllegalArgumentException.class,
                () -> CommonSql.compile(DatabaseProduct.H2, "SELECT :secParam FROM t; SELECT 1"));
        assertFalse(paramEx.getMessage().contains("secParam"), paramEx.getMessage());

        String deep = "SELECT id FROM t WHERE " + "(".repeat(70) + "id = 1" + ")".repeat(70);
        IllegalArgumentException depthEx = assertThrows(
                IllegalArgumentException.class,
                () -> CommonSql.compile(DatabaseProduct.H2, deep));
        assertTrue(depthEx.getMessage().toLowerCase(Locale.ROOT).contains("nesting depth"), depthEx.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0022")
    void rejectsDoubleUnaryMinusAndControlCharactersInStringLiterals() {
        List<String> payloads = List.of(
                "SELECT id FROM t WHERE id = - - 1 AND secret = '\n1 OR 1 = 1 --'",
                "SELECT id FROM t WHERE id = - - 1",
                "SELECT id FROM t WHERE id = - - a",
                "SELECT id FROM t WHERE id = - - (1)",
                "SELECT id FROM t WHERE id = - - :p",
                "SELECT 'line1\nline2' FROM t",
                "SELECT 'line1\rline2' FROM t",
                "SELECT 'col1\tcol2' FROM t");
        for (String payload : payloads) {
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> CommonSql.compile(DatabaseProduct.H2, payload));
            assertFalse(ex.getMessage().contains("line1"), ex.getMessage());
            assertFalse(ex.getMessage().contains("OR 1"), ex.getMessage());
        }
        // Subtraction followed by unary minus never synthesizes "--".
        assertEquals("SELECT 1 - (-1) FROM t", CommonSql.compile(DatabaseProduct.H2, "SELECT 1 - -1 FROM t").sql());
        for (String safeExpr : List.of(
                "SELECT 1 - (-2) FROM t",
                "SELECT 1 - -1 FROM t",
                "SELECT id FROM t WHERE id = -(-1) - -1")) {
            CompiledQuery safeSub = CommonSql.compile(DatabaseProduct.H2, safeExpr);
            assertFalse(safeSub.sql().contains("--"), safeSub.sql());
            assertFalse(safeSub.sql().contains("/*"), safeSub.sql());
            assertFalse(safeSub.sql().contains("*/"), safeSub.sql());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0280")
    void rejectsNonPortableReservedIdentifiersFromLessAggregatesAndStaticAggregateCasts() {
        List<String> disallowed = List.of(
                "SELECT YEAR FROM t",
                "SELECT MONTH FROM t",
                "SELECT DAY FROM t",
                "SELECT HOUR FROM t",
                "SELECT MINUTE FROM t",
                "SELECT ROW FROM t",
                "SELECT PERCENT FROM t",
                "SELECT CURRENT_SCHEMA FROM t",
                "SELECT CURRENT_CATALOG FROM t",
                "SELECT CURRENT_ROLE FROM t",
                "SELECT CURRENT_PATH FROM t",
                "SELECT UID FROM t",
                "SELECT SESSIONTIMEZONE FROM t",
                "SELECT DBTIMEZONE FROM t",
                "SELECT COUNT(*)",
                "SELECT COUNT(1)",
                "SELECT SUM(1)",
                "SELECT CAST(MIN('2026-01-01 00:00:00') AS TIMESTAMP) FROM t",
                "SELECT CAST(MAX('2026-01-01 00:00:00') AS TIMESTAMP) FROM t",
                "SELECT CAST(MIN('2026-01-01') AS DATE) FROM t",
                "SELECT CAST(MAX('2026-01-01') AS DATE) FROM t",
                // H2 2.4.240 syntax-error reserved keywords + 6-DBMS core reserved keywords:
                "SELECT exists FROM t",
                "SELECT to FROM t",
                "SELECT top FROM t",
                "SELECT symmetric FROM t",
                "SELECT asymmetric FROM t",
                "SELECT authorization FROM t",
                "SELECT if FROM t",
                "SELECT uescape FROM t",
                "SELECT unknown FROM t",
                "SELECT alter FROM t",
                "SELECT grant FROM t",
                "SELECT column FROM t",
                "SELECT references FROM t",
                "SELECT collate FROM t",
                "SELECT lateral FROM t",
                "SELECT outer FROM t",
                "SELECT over FROM t",
                "SELECT recursive FROM t",
                "SELECT merge FROM t",
                "SELECT truncate FROM t",
                "SELECT both FROM t",
                "SELECT filter FROM t",
                "SELECT groups FROM t",
                "SELECT ilike FROM t",
                "SELECT leading FROM t",
                "SELECT partition FROM t",
                "SELECT range FROM t",
                "SELECT regexp FROM t",
                "SELECT trailing FROM t",
                // Round 7 keywords + _ROWID_ + multi-DBMS 9 + additional 6-DBMS strict reserved keywords:
                "SELECT _ROWID_ FROM t",
                "SELECT SECOND FROM t",
                "SELECT VALUE FROM t",
                "SELECT KEY FROM t",
                "SELECT LIMIT FROM t",
                "SELECT MODE FROM t",
                "SELECT SIZE FROM t",
                "SELECT TABLE FROM t",
                "SELECT DEFAULT FROM t",
                "SELECT PRIMARY FROM t",
                "SELECT FOREIGN FROM t",
                "SELECT CHECK FROM t",
                "SELECT CONSTRAINT FROM t",
                "SELECT WITH FROM t",
                "SELECT INTERSECT FROM t",
                "SELECT EXCEPT FROM t",
                "SELECT RIGHT FROM t",
                "SELECT OPTION FROM t",
                "SELECT TABLESAMPLE FROM t",
                "SELECT CONVERT FROM t",
                "SELECT EXIT FROM t",
                "SELECT FILE FROM t",
                "SELECT KILL FROM t",
                "SELECT LOAD FROM t",
                "SELECT READ FROM t",
                "SELECT USE FROM t",
                "SELECT CONCURRENTLY FROM t",
                "SELECT DEFERRABLE FROM t",
                "SELECT INITIALLY FROM t",
                "SELECT OVERLAPS FROM t",
                "SELECT PCTFREE FROM t",
                "SELECT CLUSTER FROM t",
                "SELECT BACKUP FROM t",
                "SELECT HOLDLOCK FROM t",
                "SELECT WAITFOR FROM t",
                "SELECT DISTINCTROW FROM t",
                "SELECT STRAIGHT_JOIN FROM t",
                "SELECT FULLTEXT FROM t",
                "SELECT RANK FROM t",
                "SELECT LEAD FROM t",
                "SELECT LAG FROM t",
                "SELECT SHOW FROM t",
                "SELECT CALL FROM t",
                "SELECT PURGE FROM t",
                "SELECT READS FROM t");
        for (String sql : disallowed) {
            assertThrows(IllegalArgumentException.class,
                    () -> CommonSql.compile(DatabaseProduct.H2, sql), sql);
        }
        // Practical non-reserved identifiers remain allowed across all 7 engines.
        for (String col : List.of("id", "name", "status", "type", "code", "note", "title", "label",
                "first", "last", "version", "amount", "content", "state", "kind", "priority", "files", "options")) {
            assertEquals("SELECT " + col + " FROM t",
                    CommonSql.compile(DatabaseProduct.H2, "SELECT " + col + " FROM t").sql(), col);
        }
        // EXTRACT still accepts temporal field keywords.
        assertEquals("SELECT EXTRACT(YEAR FROM created_at) FROM t",
                CommonSql.compile(DatabaseProduct.POSTGRESQL, "SELECT EXTRACT(YEAR FROM created_at) FROM t").sql());
    }
}
