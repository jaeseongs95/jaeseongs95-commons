// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The patterns of {@link LikePattern} and the conditions of {@link KeywordSearch}. */
@VeridgerKind("SEC")
class SearchClausesTest {
    // TODO-CASE every wildcard of a keyword is escaped, the bracket only where the product reads it as one, and a backslash is left alone
    @ParameterizedTest
    @EnumSource
    void escapesWhatTheProductReadsAsAWildcard(DatabaseProduct product) {
        String bracket = product == DatabaseProduct.SQLSERVER ? "![" : "[";
        assertEquals("%a!%b!_c!!d\\e" + bracket + "f]%", LikePattern.contains(product, "a%b_c!d\\e[f]"));
        assertEquals("100!%%", LikePattern.startsWith(product, "100%"));
        assertEquals("%!_id", LikePattern.endsWith(product, "_id"));
    }

    // TODO-CASE a keyword is searched in every column, and the keywords are joined by OR or by AND
    @Test
    void joinsColumnsAndKeywords() {
        KeywordSearch any = new KeywordSearch(List.of("title", "d.summary"), KeywordSearch.Match.ANY);

        KeywordSearch.Condition condition = any.condition(DatabaseProduct.H2, List.of("one", "tw_"));

        assertEquals("((LOWER(title) LIKE LOWER(:keyword0) ESCAPE '!' OR LOWER(d.summary) LIKE LOWER(:keyword0) ESCAPE '!') OR "
                + "(LOWER(title) LIKE LOWER(:keyword1) ESCAPE '!' OR LOWER(d.summary) LIKE LOWER(:keyword1) ESCAPE '!'))", condition.sql());
        assertEquals(Map.of("keyword0", "%one%", "keyword1", "%tw!_%"), condition.parameters());
        assertEquals("((LOWER(title) LIKE LOWER(:keyword0) ESCAPE '!') AND (LOWER(title) LIKE LOWER(:keyword1) ESCAPE '!'))",
                new KeywordSearch(List.of("title"), KeywordSearch.Match.ALL).condition(DatabaseProduct.H2, List.of("a", "b")).sql());
    }

    // TODO-CASE the text without values is that of the condition for as many keywords, and no keyword is refused
    @Test
    void writesTheTextBeforeTheValuesAreKnown() {
        KeywordSearch search = new KeywordSearch(List.of("title", "d.summary"), KeywordSearch.Match.ALL);

        assertEquals("((LOWER(title) LIKE LOWER(:keyword0) ESCAPE '!' OR LOWER(d.summary) LIKE LOWER(:keyword0) ESCAPE '!') AND "
                + "(LOWER(title) LIKE LOWER(:keyword1) ESCAPE '!' OR LOWER(d.summary) LIKE LOWER(:keyword1) ESCAPE '!'))", search.sql(2));
        assertEquals(search.condition(DatabaseProduct.H2, List.of("a", "b")).sql(), search.sql(2));
        assertThrows(IllegalArgumentException.class, () -> search.sql(0));
    }

    // TODO-CASE a search without a column, without a keyword or with a name that is no column is refused
    @Test
    void refusesASearchThatWouldBeNoCondition() {
        assertThrows(IllegalArgumentException.class, () -> new KeywordSearch(List.of(), KeywordSearch.Match.ANY));
        assertThrows(IllegalArgumentException.class, () -> new KeywordSearch(List.of("title) OR (1=1"), KeywordSearch.Match.ANY));
        KeywordSearch search = new KeywordSearch(List.of("title"), KeywordSearch.Match.ALL);
        assertThrows(IllegalArgumentException.class, () -> search.condition(DatabaseProduct.H2, List.of()));
    }
}
