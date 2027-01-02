// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import org.h2.jdbcx.JdbcDataSource;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/** Dollar quoted strings in a script: one statement, whatever stands in them. */
@VeridgerKind("MIG")
class DollarQuoteTest {
    private static final String FUNCTION = """
            CREATE FUNCTION f() RETURNS text LANGUAGE plpgsql AS $body$
            BEGIN RETURN 'a;b'; -- it's ${varchar(3)} NOT NULL DEFAULT 1
            END;
            $body$""";

    private static List<String> split(@Untainted String script, boolean dollarQuotes) {
        return ScriptTranslator.sentences(script, dollarQuotes).stream().map(ScriptTranslator.Sentence::code).toList();
    }

    // TODO-CASE 달러 인용 안의 세미콜론은 문장을 나누지 않고 안의 글은 번역하지 않음
    @Test
    void aDollarQuotedBodyIsOneStatementAndIsNotTranslated() {
        String script = FUNCTION + ";\nSELECT $$x;y$$;";

        assertEquals(List.of(FUNCTION, "SELECT $$x;y$$"), split(script, true));
        assertEquals(script, new ScriptTranslator(DatabaseProduct.POSTGRESQL).translate(script));
        assertTrue(ScriptTranslator.hasDollarQuotes(script, true));
    }

    // TODO-CASE 식별자 안의 $, 닫히지 않은 $, 달러 인용이 없는 제품의 $는 글자 그대로
    @Test
    void aDollarSignThatOpensNothingIsAnOrdinaryCharacter() {
        assertEquals(List.of("SELECT a$$ FROM t", "SELECT b$$ FROM t"), split("SELECT a$$ FROM t; SELECT b$$ FROM t;", true));
        assertEquals(List.of("SELECT $$", "SELECT $1", "SELECT 2"), split("SELECT $$; SELECT $1; SELECT 2", true));
        assertEquals(List.of("SELECT $$a", "b$$"), split("SELECT $$a;b$$", false));
        assertFalse(ScriptTranslator.hasDollarQuotes("SELECT '$$x$$' FROM t -- $$y$$", true));
        assertFalse(DatabaseProduct.MARIADB.ddl().dollarQuotes());
    }

    // TODO-CASE 달러 인용이 있는 스크립트는 문장 그대로 데이터베이스에서 실행됨
    @Test
    void aScriptWithADollarQuotedStringRunsAsItsStatements() throws SQLException {
        JdbcDataSource database = new JdbcDataSource();
        database.setURL("jdbc:h2:mem:" + UUID.randomUUID());
        try (Connection connection = database.getConnection()) {
            TableChanges.populate(connection, "V1.sql", "CREATE TABLE t (a VARCHAR(20));\nINSERT INTO t VALUES ($$x;\n-- y$$)", true);
            try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery("SELECT a FROM t")) {
                assertTrue(row.next());
                assertEquals("x;\n-- y", row.getString(1));
            }
        }
    }
}
