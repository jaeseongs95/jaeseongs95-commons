// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.util.ArrayList;
import java.util.List;

import org.springframework.core.convert.converter.Converter;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;
import io.github.jaeseongs95.commons.database.content.ContentText;

/** Every conversion the entities of an application need of Spring Data JDBC: the times ({@link UtcTimestampColumns}) and the content columns ({@link ContentText}). */
public final class EntityConverters {
    private EntityConverters() {
    }

    /**
     * The converters, for the custom conversions of a context that gives its own codec.
     *
     * @param codec the content column codec used for {@link ContentText} conversions
     * @param timestamps the precision of the {@code TIMESTAMP} columns
     * @return immutable list of JDBC converters
     */
    public static List<Converter<?, ?>> of(ContentColumnCodec codec, Timestamps timestamps) {
        List<Converter<?, ?>> converters = new ArrayList<>(UtcTimestampColumns.converters(timestamps));
        converters.addAll(ContentText.converters(codec));
        return List.copyOf(converters);
    }
}
