// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.database.ReversedContent;

/** {@link ContentText} holds the written text; its two converters pass it through the application's codec. */
@VeridgerKind("UNIT")
class ContentTextTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0810")
    void theColumnHoldsTheEncodedFormAndTheValueIsTheWrittenText() {
        ContentColumnCodec codec = new ReversedContent();

        assertEquals("cba", new ContentText.ToColumn(codec).convert(new ContentText("abc")));
        assertEquals(new ContentText("abc"), new ContentText.FromColumn(codec).convert("cba"));
        List<Converter<?, ?>> converters = ContentText.converters(codec);
        assertEquals(2, converters.size());
        ContentText.ToColumn writer = (ContentText.ToColumn) converters.get(0);
        ContentText.FromColumn reader = (ContentText.FromColumn) converters.get(1);
        assertEquals("zyx", writer.convert(new ContentText("xyz")));
        assertEquals(new ContentText("xyz"), reader.convert("zyx"));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0811")
    void noValueStaysNoValueAndIsNeverAnInstance() {
        assertNull(ContentText.of(nullValue()));
        assertNull(ContentText.textOf(nullValue()));
        assertEquals("a", ContentText.textOf(ContentText.of("a")));
        assertThrows(NullPointerException.class, () -> new ContentText(nullValue()));
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }
}
