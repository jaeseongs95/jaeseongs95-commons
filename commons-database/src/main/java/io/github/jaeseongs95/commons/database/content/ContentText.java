// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The text of a content column as written, held by the entities and the query parameters of Spring Data JDBC so that one pair of converters passes it through the application's
 * {@link ContentColumnCodec}: the database sees the stored form, everything above the repositories sees a plain {@code String}. A column without a value is a null reference,
 * never an instance, so {@code null} stays {@code null}. An entity names such a property {@value #STORED_PREFIX} and then the name its column is made of, and gives the value out
 * under that name (a record that only its own store reads may keep the column's name and convert there). Converters are registered with Spring Data JDBC as its custom conversions
 * (<a href="https://docs.spring.io/spring-data/relational/reference/jdbc/mapping.html#jdbc.custom-converters">Spring Data JDBC, custom converters</a>).
 */
public record ContentText(@JsonValue String text) {
    /** What the name of an entity's property of this type begins with; its column is named by the rest of the name. */
    public static final String STORED_PREFIX = "stored";

    public ContentText {
        Objects.requireNonNull(text, "text");
    }

    /** The value holding {@code text}; null for null. */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static @Nullable ContentText of(@Nullable String text) {
        return text == null ? null : new ContentText(text);
    }

    /** The text a value holds; null for null. */
    public static @Nullable String textOf(@Nullable ContentText content) {
        return content == null ? null : content.text();
    }

    /** The conversions Spring Data JDBC needs for this type, over the application's codec. */
    public static List<Converter<?, ?>> converters(ContentColumnCodec codec) {
        return List.of(new ToColumn(codec), new FromColumn(codec));
    }

    /** The stored form of a text. */
    @WritingConverter
    static final class ToColumn implements Converter<ContentText, String> {
        private final ContentColumnCodec codec;

        ToColumn(ContentColumnCodec codec) {
            this.codec = codec;
        }

        @Override
        public String convert(ContentText content) {
            return Objects.requireNonNull(codec.encode(content.text()), "encoded content");
        }
    }

    /** The text of a stored form. */
    @ReadingConverter
    static final class FromColumn implements Converter<String, ContentText> {
        private final ContentColumnCodec codec;

        FromColumn(ContentColumnCodec codec) {
            this.codec = codec;
        }

        @Override
        public ContentText convert(String stored) {
            return new ContentText(Objects.requireNonNull(codec.decode(stored), "decoded content"));
        }
    }
}
