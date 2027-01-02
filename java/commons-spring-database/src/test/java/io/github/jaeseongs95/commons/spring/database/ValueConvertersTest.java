// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.converter.GenericConverter;
import org.springframework.core.convert.support.GenericConversionService;
import org.springframework.data.convert.CustomConversions;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class ValueConvertersTest {
    private record Code(String value) {
    }

    // TODO-CASE the converter pair of a value type is taken by Spring Data for reading and writing its one text column
    @Test
    void aValueIsReadAndWrittenAsItsText() {
        List<GenericConverter> converters = ValueConverters.of(Code.class, Code::new, Code::value);
        CustomConversions conversions = new CustomConversions(CustomConversions.StoreConversions.NONE, converters);
        GenericConversionService service = new GenericConversionService();
        conversions.registerConvertersIn(service);

        assertTrue(conversions.hasCustomWriteTarget(Code.class, String.class));
        assertTrue(conversions.hasCustomReadTarget(String.class, Code.class));
        assertEquals(new Code("a"), service.convert("a", Code.class));
        assertEquals("a", service.convert(new Code("a"), String.class));
        TypeDescriptor text = TypeDescriptor.valueOf(String.class);
        TypeDescriptor code = TypeDescriptor.valueOf(Code.class);
        assertNull(converters.get(0).convert(null, text, code));
        assertNull(converters.get(1).convert(null, code, text));
    }
}
