// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.jdbc.core.convert.JdbcCustomConversions;
import org.springframework.data.jdbc.core.dialect.JdbcH2Dialect;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.content.ContentColumnCodec;
import io.github.jaeseongs95.commons.database.content.ContentText;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class EntityConvertersTest {
    @Test
    void combinesTimestampAndContentConvertersAsImmutableList() {
        List<Converter<?, ?>> converters = EntityConverters.of(ContentColumnCodec.asWritten(), new Timestamps(ChronoUnit.MICROS));
        assertEquals(5, converters.size());
        assertThrows(UnsupportedOperationException.class, converters::clear);

        JdbcCustomConversions custom = JdbcCustomConversions.of(JdbcH2Dialect.INSTANCE, converters);
        assertTrue(custom.hasCustomWriteTarget(Instant.class, LocalDateTime.class));
        assertTrue(custom.hasCustomReadTarget(Timestamp.class, Instant.class));
        assertTrue(custom.hasCustomReadTarget(LocalDateTime.class, Instant.class));
        assertTrue(custom.hasCustomWriteTarget(ContentText.class, String.class));
        assertTrue(custom.hasCustomReadTarget(String.class, ContentText.class));
    }
}
