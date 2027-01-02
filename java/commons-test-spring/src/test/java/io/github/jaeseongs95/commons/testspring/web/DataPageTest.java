// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

/** What a page was given is read from its document. */
@VeridgerKind("UNIT")
class DataPageTest {

    // TODO-CASE The component, the address and the properties of a page are read from the script of the asked element.
    @Test
    void theDataOfAPageIsRead() {
        DataPage page = DataPage.ofDocument(Documents.page("items", """
                {"app":{"csrf":"t"},"on":true,"none":null,"list":[{"id":"1","name":"a"},{"id":"2","name":"b"}],"errors":{"name":"taken"}}"""), Documents.FIELDS);

        assertEquals("items", page.component());
        assertEquals("/items", page.url());
        assertEquals("t", page.csrf());
        assertTrue(page.flag("/on"));
        assertFalse(page.flag("/absent"));
        assertNull(page.text("/none"));
        assertNull(page.text("/absent"));
        assertEquals("1", page.text("/list/0/id"));
        assertEquals(List.of("a", "b"), page.texts("/list", "/name"));
        assertEquals("b", page.entry("/list", "/id", "2").path("name").asString());
        assertThrows(AssertionError.class, () -> page.entry("/list", "/id", "3"));
        assertEquals(Map.of("name", "taken"), page.entries("/errors"));
        assertEquals(Map.of(), page.entries("/absent"));
        assertTrue(page.everything().contains("taken"));
    }

    // TODO-CASE A document without a page of the asked element, and a page without a CSRF token, fail.
    @Test
    void whatIsMissingFails() {
        String document = Documents.page("items", "{}");

        assertThrows(AssertionError.class, () -> DataPage.ofDocument(document, new DataPage.Fields("other", "/app/csrf")));
        assertThrows(AssertionError.class, () -> DataPage.ofDocument("<html></html>", Documents.FIELDS));
        assertThrows(AssertionError.class, () -> DataPage.ofDocument(document, Documents.FIELDS).csrf());
    }
}
