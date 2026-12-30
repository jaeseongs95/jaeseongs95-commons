// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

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
            "SELECT CAST(SECRET_TOK AS INTEGER) FROM t",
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
            "SELECT x FROM t WHERE a NOT = 1");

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
}
