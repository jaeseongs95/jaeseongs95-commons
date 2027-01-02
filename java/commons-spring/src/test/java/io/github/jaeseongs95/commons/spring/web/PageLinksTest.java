// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import jakarta.servlet.http.Cookie;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Page;

@VeridgerKind("UNIT")
class PageLinksTest {

    private static final PageLinks.Names NAMES = PageLinks.Names.DEFAULT;
    private static final PageLinks.Settings SETTINGS = new PageLinks.Settings(List.of(10, 15, 25, 50, 100), 25, 100, "ROWS");

    private static Map<String, String> filters() {
        Map<String, String> filters = new LinkedHashMap<>();
        filters.put("project", "p1");
        filters.put("owner", "");
        return filters;
    }

    private static PageLinks links(PageLinks.Place place, Page<String> page) {
        return PageLinks.of("/tasks", filters(), NAMES, 25, place, page);
    }

    // TODO-CASE The first page has no link back, and a link to the next page exists only when there is a next cursor.
    @Test
    void theFirstPage() {
        PageLinks first = links(PageLinks.Place.FIRST, Page.of(List.of("a"), true, "C1"));
        PageLinks only = links(PageLinks.Place.FIRST, Page.of(List.of("a"), false, null));

        assertThat(first).isEqualTo(new PageLinks(25, 1, null, null, "/tasks?project=p1&limit=25&cursor=C1&page=2"));
        assertThat(only).isEqualTo(new PageLinks(25, 1, null, null, null));
    }

    // TODO-CASE A page read after a cursor leads back by the cursor of its first row, and on by its next cursor.
    @Test
    void aPageAfterACursor() {
        PageLinks third = links(new PageLinks.Place("C2", null, 3), Page.of(List.of("e", "f"), true, "C3").precededBy(item -> "B-" + item));

        assertThat(third).isEqualTo(new PageLinks(25, 3, "/tasks?project=p1&limit=25", "/tasks?project=p1&limit=25&before=B-e&page=2",
                "/tasks?project=p1&limit=25&cursor=C3&page=4"));
    }

    // TODO-CASE A page read before a cursor leads further back while rows precede it, and is the first page where none do.
    @Test
    void aPageBeforeACursor() {
        Function<String, String> first = item -> "B-" + item;
        Function<String, String> last = item -> "C-" + item;

        PageLinks middle = links(new PageLinks.Place(null, "B-e", 2), Page.fromLookbehind(List.of("d", "c", "b"), 2, first, last));
        PageLinks start = links(new PageLinks.Place(null, "B-c", 7), Page.fromLookbehind(List.of("b", "a"), 2, first, last));

        assertThat(middle).isEqualTo(new PageLinks(25, 2, "/tasks?project=p1&limit=25", "/tasks?project=p1&limit=25&before=B-c",
                "/tasks?project=p1&limit=25&cursor=C-d&page=3"));
        assertThat(start).isEqualTo(new PageLinks(25, 1, "/tasks?project=p1&limit=25", null, "/tasks?project=p1&limit=25&cursor=C-b&page=2"));
    }

    // TODO-CASE A position whose rows are gone leads to the first page.
    @Test
    void anEmptyPageAtAPositionLeadsToTheFirstPage() {
        for (PageLinks.Place place : List.of(new PageLinks.Place("C9", null, 9), new PageLinks.Place(null, "B1", 2))) {
            PageLinks empty = links(place, Page.of(List.of(), false, null));

            assertThat(empty.previousHref()).isEqualTo("/tasks?project=p1&limit=25");
            assertThat(empty.firstHref()).isEqualTo("/tasks?project=p1&limit=25");
            assertThat(empty.nextHref()).isNull();
        }
    }

    // TODO-CASE However many pages are walked through, an address holds one cursor alone.
    @Test
    void anAddressDoesNotGrowWithTheWalk() {
        PageLinks.Place place = PageLinks.Place.FIRST;
        PageLinks links = links(place, Page.of(List.of("a"), true, "C1"));
        for (int step = 1; step <= 500; step++) {
            place = new PageLinks.Place("C" + step, null, links.number() + 1);
            links = links(place, Page.of(List.of("a"), true, "C" + (step + 1)).precededBy(item -> "B1"));
        }

        assertThat(links.number()).isEqualTo(501);
        assertThat(links.nextHref()).isEqualTo("/tasks?project=p1&limit=25&cursor=C501&page=502");
    }

    // TODO-CASE An address holds one position, and a second list of a page has names of its own.
    @Test
    void onePositionForEachList() {
        assertThat(new PageLinks.Place("C1", "B1", null)).isEqualTo(new PageLinks.Place(null, "B1", null));
        assertThat(new PageLinks.Place(" ", "", null)).isEqualTo(PageLinks.Place.FIRST);
        PageLinks.Names second = new PageLinks.Names("limit", "ccursor", "cbefore", "cpage");

        String current = PageLinks.current("/oauth", Map.of("cursor", "X"), second, 10, new PageLinks.Place("C1", null, 2));

        assertThat(current).isEqualTo("/oauth?cursor=X&limit=10&ccursor=C1&cpage=2");
        assertThat(PageLinks.first("/oauth", Map.of(), second, 10)).isEqualTo("/oauth?limit=10");
    }

    private static MockHttpServletRequest rows(@Nullable String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("ROWS", value));
        return request;
    }

    // TODO-CASE The rows of a page are those the address asks for within the bounds, else those the browser chose, and a fitting number only lowers a list of its own.
    @Test
    void theRowsOfAPage() {
        assertThat(SETTINGS.limitOf(null, new MockHttpServletRequest())).isEqualTo(25);
        assertThat(SETTINGS.limitOf(0, rows("10"))).isEqualTo(1);
        assertThat(SETTINGS.limitOf(1_000, rows("10"))).isEqualTo(100);
        assertThat(SETTINGS.limitOf(null, rows("10"))).isEqualTo(10);
        assertThat(SETTINGS.limitOf(null, rows("50"))).isEqualTo(50);
        assertThat(SETTINGS.limitOf(null, 10, rows("50"))).isEqualTo(50);
        assertThat(SETTINGS.limitOf(null, rows("fit-25"))).isEqualTo(25);
        assertThat(SETTINGS.limitOf(null, 10, rows("fit-25"))).isEqualTo(10);
        assertThat(SETTINGS.limitOf(null, 10, rows("fit-15"))).isEqualTo(10);
        assertThat(SETTINGS.limitWithoutBrowser(null)).isEqualTo(25);
        assertThat(SETTINGS.limitWithoutBrowser(1_000)).isEqualTo(100);
    }

    // TODO-CASE A cookie that holds none of the offered sizes is ignored, and bounds that cannot hold are refused.
    @Test
    void whatIsNotTaken() {
        for (String value : new String[] {"", "11", "1000", "-10", "010", "ten", "fit-", "fit-11", "fit-fit-10"}) {
            assertThat(SETTINGS.limitOf(null, rows(value))).as(value).isEqualTo(25);
            assertThat(SETTINGS.limitOf(null, 10, rows(value))).as(value).isEqualTo(10);
        }
        assertThat(SETTINGS.limitOf(null, rows(null))).isEqualTo(25);
        assertThatThrownBy(() -> new PageLinks.Settings(List.of(), 25, 100, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageLinks.Settings(List.of(200), 25, 100, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PageLinks.Settings(List.of(10), 101, 100, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
