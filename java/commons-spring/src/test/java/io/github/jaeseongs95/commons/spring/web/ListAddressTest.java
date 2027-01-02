// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ListAddressTest {

    private static final Set<String> NAMES = Set.of("q", "scope", "limit");

    // TODO-CASE An address of the list is read back with its decoded values, blank values and empty pairs left out.
    @Test
    void anAddressOfTheListIsRead() {
        ListAddress.Query query = ListAddress.parse("/items?q=night+ly%21&scope=a,b&scope=c&&limit=&q", "/items", NAMES, 200).orElseThrow();

        assertThat(query.parameters()).isEqualTo(Map.of("q", List.of("night ly!"), "scope", List.of("a,b", "c")));
        assertThat(query.parameters().keySet()).containsExactly("q", "scope");
        assertThat(query.first("q")).isEqualTo("night ly!");
        assertThat(query.first("limit")).isNull();
        assertThat(query.all("scope")).containsExactly("a,b", "c");
        assertThat(query.all("limit")).isEmpty();
        assertThat(ListAddress.parse("/items", "/items", NAMES, 200).orElseThrow().parameters()).isEmpty();
        assertThat(ListAddress.parse("/items?", "/items", NAMES, 200).orElseThrow().parameters()).isEmpty();
    }

    // TODO-CASE Another site or path, a fragment, a backslash, a control character, an unknown name and a broken escape are no address of the list.
    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example/items", "//evil.example/items", "/items/../other", "/itemsx", "/items/delete", "/other?q=a", "items?q=a",
        "/items?q=a#frag", "/items?q=a\\b", "/items?q=a\r\nLocation:x", "/items?q=a\u007fb", "/items?q=a\u0085b", "/items?evil=1", "/items?evil", "/items?%zz=a",
        "/items?q=%zz", "/items?q=%E0%A4%A", " /items", ""})
    void anyOtherTextIsRefused(String text) {
        assertThat(ListAddress.parse(text, "/items", NAMES, 200)).isEmpty();
    }

    // TODO-CASE The length an address may have is the caller's, and a missing address is none.
    @Test
    void theLengthIsTheCallers() {
        String longest = "/items?q=" + "a".repeat(11);

        assertThat(ListAddress.parse(longest, "/items", NAMES, longest.length()).orElseThrow().first("q")).hasSize(11);
        assertThat(ListAddress.parse(longest + "a", "/items", NAMES, longest.length())).isEmpty();
        assertThat(ListAddress.parse(null, "/items", NAMES, 200)).isEmpty();
        assertThatThrownBy(() -> ListAddress.parse("/items", "/items", NAMES, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE Only the path of the list, with or without a query, is a way back to it.
    @Test
    void onlyTheListIsTheList() {
        assertThat(ListAddress.isListOf("/items", "/items")).isTrue();
        assertThat(ListAddress.isListOf("/items", "/items?q=a")).isTrue();
        for (String other : new String[] {"/itemsx", "/items/1", "//items", "https://evil.example/items", "/items?q=a#b", "/items?a\\b", "/items?a\n", ""}) {
            assertThat(ListAddress.isListOf("/items", other)).as(other).isFalse();
        }
        assertThat(ListAddress.isListOf("/items", null)).isFalse();
    }
}
