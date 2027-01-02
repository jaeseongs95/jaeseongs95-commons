// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;

import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.relational.core.dialect.LimitClause;
import org.springframework.data.relational.core.dialect.RenderContextFactory;
import org.springframework.data.relational.core.sql.Column;
import org.springframework.data.relational.core.sql.Select;
import org.springframework.data.relational.core.sql.StatementBuilder;
import org.springframework.data.relational.core.sql.Table;
import org.springframework.data.relational.core.sql.render.SqlRenderer;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/** Cases: the row limit of every dialect, alone and in a derived query, is written with the digits 0 to 9 in locales that write numbers in others. */
@VeridgerKind("UNIT")
class RowLimitLocaleTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0780")
    @ValueSource(strings = {"ar-EG", "hi-IN-u-nu-deva", "th-TH-u-nu-thai"})
    @ResourceLock(Resources.LOCALE)
    void writesTheDigitsZeroToNineWhateverTheDefaultLocale(String tag) {
        Locale previous = Locale.getDefault();
        Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
        Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
        Locale.setDefault(Locale.forLanguageTag(tag));
        try {
            for (DatabaseProduct product : DatabaseProduct.values()) {
                SqlDialect dialect = product.dialect();
                LimitClause limit = dialect.limit();
                assertAsciiDigits(product, limit.getLimit(7), "7");
                assertAsciiDigits(product, limit.getOffset(3), "3");
                assertAsciiDigits(product, limit.getLimitOffset(7, 3), "7", "3");

                Table table = Table.create("item");
                SqlRenderer renderer = SqlRenderer.create(new RenderContextFactory(dialect).createRenderContext());
                Select limited = StatementBuilder.select(Column.create("id", table)).from(table).limit(7).build();
                assertAsciiDigits(product, renderer.render(limited), "7");
                Select paged = StatementBuilder.select(Column.create("id", table)).from(table).limitOffset(7, 3).build();
                assertAsciiDigits(product, renderer.render(paged), "7", "3");
            }
        } finally {
            Locale.setDefault(previous);
            Locale.setDefault(Locale.Category.FORMAT, previousFormat);
            Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
        }
    }

    private static void assertAsciiDigits(DatabaseProduct product, String sql, String... numbers) {
        assertTrue(sql.chars().noneMatch(c -> Character.isDigit(c) && (c < '0' || c > '9')), () -> product + ": " + sql);
        for (String number : numbers) {
            assertTrue(sql.contains(number), () -> product + ": " + sql);
        }
    }
}
