// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** Security tests for {@link ColumnTypeTemplates} and {@link ColumnTypeOverrides} allowlist validation. */
@VeridgerKind("SEC")
class ColumnTypeTemplatesSecurityTest {
    // Characters that look like ASCII ones, by code point so that a reader can tell them apart.
    private static final String FULL_WIDTH_ONE = Character.toString(0xFF11);
    private static final String FULL_WIDTH_ZERO = Character.toString(0xFF10);
    private static final String CYRILLIC_A = Character.toString(0x0410);

    @Test
    @VeridgerCase("CF-TC-SEC-0023")
    void acceptsOnlyWhitelistedGrammarTemplatesAndRejectsInjectionWithoutEchoingInput() {
        assertEquals(
                java.util.Set.of("boolean", "smallint", "integer", "bigint", "decimal", "char", "varchar", "nvarchar", "clob", "date", "timestamp", "varbinary", "blob"),
                ColumnTypeTemplates.allowedKeys());
        assertEquals("BIGINT UNSIGNED", ColumnTypeTemplates.validate("bigint", "  bigint   unsigned  "));
        assertEquals("TIMESTAMP WITH TIME ZONE", ColumnTypeTemplates.validate("timestamp", "timestamp with time zone"));
        assertEquals("TIMESTAMP WITHOUT TIME ZONE", ColumnTypeTemplates.validate("timestamp", "TIMESTAMP WITHOUT TIME ZONE"));
        assertEquals("TIMESTAMP WITH LOCAL TIME ZONE", ColumnTypeTemplates.validate("timestamp", "TIMESTAMP WITH LOCAL TIME ZONE"));
        assertEquals("VARCHAR(32) FOR BIT DATA", ColumnTypeTemplates.validate("varchar", "varchar(32) for bit data"));
        assertEquals("CHAR(16) FOR BIT DATA", ColumnTypeTemplates.validate("char", "CHAR(16) FOR BIT DATA"));
        assertEquals("VARCHAR({length} CODEUNITS32)", ColumnTypeTemplates.validate("varchar", "varchar({length} codeunits32)"));
        assertEquals("VARCHAR2({length} CHAR)", ColumnTypeTemplates.validate("nvarchar", "VARCHAR2({length} CHAR)"));
        assertEquals("CHAR({length} BYTE)", ColumnTypeTemplates.validate("char", "CHAR({length} BYTE)"));
        assertEquals("NVARCHAR(MAX)", ColumnTypeTemplates.validate("clob", "nvarchar(max)"));
        assertEquals("VARBINARY(MAX)", ColumnTypeTemplates.validate("blob", "varbinary(max)"));
        assertEquals("DECIMAL({precision}, {scale})", ColumnTypeTemplates.validate("decimal", "decimal({precision},{scale})"));
        assertEquals("DECIMAL(10, 0)", ColumnTypeTemplates.validate("decimal", "DECIMAL(10, 0)"));
        assertEquals("DOUBLE PRECISION", ColumnTypeTemplates.validate("decimal", "double precision"));
        assertEquals("CHARACTER LARGE OBJECT(2147483647)", ColumnTypeTemplates.validate("clob", "character large object(2147483647)"));
        assertEquals("BINARY LARGE OBJECT(2147483647)", ColumnTypeTemplates.validate("blob", "binary large object(2147483647)"));
        assertEquals("CHARACTER VARYING({length})", ColumnTypeTemplates.validate("varchar", "character varying({length})"));
        assertEquals("VARCHAR(50 CODEUNITS32)", ColumnTypeTemplates.renderLength("varchar", "VARCHAR({length} CODEUNITS32)", 50));
        assertEquals("DECIMAL(18, 4)", ColumnTypeTemplates.renderDecimal("DECIMAL({precision}, {scale})", 18, 4));

        // Disallowed override keys (including booleanLiteral and identityClause).
        for (String badKey : List.of("booleanLiteral", "identityClause", "time", "SECRET_KEY", "")) {
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> ColumnTypeTemplates.validate(badKey, "TEXT"));
            assertFalse(ex.getMessage().contains("SECRET_KEY"), ex.getMessage());
        }

        // Control chars, punctuation, DDL injection, out-of-paren units, bad placeholders, unknown types.
        List<String> rejectedTemplates = List.of(
                "VARCHAR(10)\tCHAR",
                "VARCHAR(10)\r\nDROP TABLE SECRET_TOK",
                "VARCHAR(10); DROP TABLE SECRET_TOK",
                "VARCHAR(10) -- SECRET_TOK",
                "VARCHAR(10) /* SECRET_TOK */",
                "VARCHAR(10) 'SECRET_TOK'",
                "VARCHAR(10) \"SECRET_TOK\"",
                "VARCHAR(10)\\SECRET_TOK",
                "schema.SECRET_TOK",
                "VARCHAR(10) CHAR",
                "VARCHAR(10) BYTE",
                "VARCHAR(10) OCTETS",
                "VARCHAR(10) CODEUNITS16",
                "VARCHAR(10) CODEUNITS32",
                "VARCHAR(MAX CHAR)",
                "VARCHAR(0)",
                "VARCHAR(01)",
                "VARCHAR({ length })",
                "VARCHAR({precision})",
                "VARCHAR({scale})",
                "DECIMAL({length})",
                "DECIMAL(10, 01)",
                "BIGINT({length})",
                "TIMESTAMP({precision})",
                "CUSTOM_EVIL_TYPE",
                "VARCHAR((10))",
                "VARCHAR(10",
                "VARCHAR(10) EXTRA_MODIFIER",
                "VARCHAR(10) REFERENCES other(id)",
                "VARCHAR(10) DEFAULT 'x'",
                "VARCHAR(" + FULL_WIDTH_ONE + FULL_WIDTH_ZERO + ")",
                "V" + CYRILLIC_A + "RCHAR(10)");
        for (String bad : rejectedTemplates) {
            String key = bad.startsWith("DECIMAL") ? "decimal"
                    : bad.startsWith("BIGINT") ? "bigint"
                    : bad.startsWith("TIMESTAMP") ? "timestamp"
                    : "varchar";
            IllegalArgumentException ex = assertThrows(
                    IllegalArgumentException.class,
                    () -> ColumnTypeTemplates.validate(key, bad),
                    bad);
            assertFalse(ex.getMessage().contains("SECRET_TOK"), ex.getMessage());
            assertFalse(ex.getMessage().contains("CUSTOM_EVIL_TYPE"), ex.getMessage());
            assertFalse(ex.getMessage().contains("EXTRA_MODIFIER"), ex.getMessage());
        }

        // A length type takes one argument, and a scale no larger than its precision.
        for (String[] wrong : new String[][] {{"varchar", "VARCHAR(10, 2)"}, {"char", "CHAR({length}, 1)"}, {"nvarchar", "NVARCHAR(10, 10)"}, {"decimal", "DECIMAL(2, 10)"},
                {"decimal", "NUMERIC(10, 11)"}}) {
            assertThrows(IllegalArgumentException.class, () -> ColumnTypeTemplates.validate(wrong[0], wrong[1]), wrong[1]);
        }
        assertEquals("DECIMAL(10, 10)", ColumnTypeTemplates.validate("decimal", "DECIMAL(10, 10)"));

        // Duplicate normalized keys rejected.
        assertThrows(
                IllegalArgumentException.class,
                () -> new ColumnTypeOverrides(Map.of("VARCHAR", "TEXT", "varchar", "VARCHAR(10)"), Map.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ColumnTypeOverrides(Map.of(), Map.of("H2", Map.of("clob", "TEXT"), "h2", Map.of("blob", "BYTEA"))));
        IllegalArgumentException badProduct = assertThrows(
                IllegalArgumentException.class,
                () -> new ColumnTypeOverrides(Map.of(), Map.of("bad.product;SECRET_PROD", Map.of("clob", "TEXT"))));
        assertFalse(badProduct.getMessage().contains("SECRET_PROD"), badProduct.getMessage());
    }
}
