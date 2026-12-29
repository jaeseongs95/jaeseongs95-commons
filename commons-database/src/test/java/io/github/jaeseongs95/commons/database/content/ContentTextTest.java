// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.test.database.ReversedContent;

/** {@link ContentText} holds the written text; its two converters pass it through the application's codec. */
class ContentTextTest {
    @Test
    void theColumnHoldsTheEncodedFormAndTheValueIsTheWrittenText() {
        ContentColumnCodec codec = new ReversedContent();

        assertEquals("cba", new ContentText.ToColumn(codec).convert(new ContentText("abc")));
        assertEquals(new ContentText("abc"), new ContentText.FromColumn(codec).convert("cba"));
        assertEquals(2, ContentText.converters(codec).size());
    }

    @Test
    void noValueStaysNoValueAndIsNeverAnInstance() {
        assertNull(ContentText.of(null));
        assertNull(ContentText.textOf(null));
        assertEquals("a", ContentText.textOf(ContentText.of("a")));
        assertThrows(NullPointerException.class, () -> new ContentText(null));
    }
}
