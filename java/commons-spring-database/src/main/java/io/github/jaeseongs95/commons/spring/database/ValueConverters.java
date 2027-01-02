// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.converter.GenericConverter;
import org.springframework.data.convert.ReadingConverter;
import org.springframework.data.convert.WritingConverter;

/**
 * The converters of a value type that is stored as one text column, such as a record of one text. A converter class cannot be made by a generic lambda, since its types are
 * read from the class, so each of these names its pair of types itself.
 */
public final class ValueConverters {
    private ValueConverters() {
    }

    /**
     * The reading and the writing converter of a value type, for the custom conversions of Spring Data.
     *
     * @param <T> the value type
     * @param type the value type
     * @param read makes the value of the stored text
     * @param write gives the text that is stored
     * @return the two converters; a missing value stays missing in both directions
     */
    public static <T> List<GenericConverter> of(Class<T> type, Function<String, T> read, Function<T, String> write) {
        return List.of(new Reading<>(type, read), new Writing<>(type, write));
    }

    @ReadingConverter
    private static final class Reading<T> implements GenericConverter {
        private final Class<T> type;
        private final Function<String, T> read;

        private Reading(Class<T> type, Function<String, T> read) {
            this.type = type;
            this.read = read;
        }

        @Override
        public Set<ConvertiblePair> getConvertibleTypes() {
            return Set.of(new ConvertiblePair(String.class, type));
        }

        @Override
        public @Nullable Object convert(@Nullable Object source, TypeDescriptor sourceType, TypeDescriptor targetType) {
            return source == null ? null : read.apply((String) source);
        }
    }

    @WritingConverter
    private static final class Writing<T> implements GenericConverter {
        private final Class<T> type;
        private final Function<T, String> write;

        private Writing(Class<T> type, Function<T, String> write) {
            this.type = type;
            this.write = write;
        }

        @Override
        public Set<ConvertiblePair> getConvertibleTypes() {
            return Set.of(new ConvertiblePair(type, String.class));
        }

        @Override
        public @Nullable Object convert(@Nullable Object source, TypeDescriptor sourceType, TypeDescriptor targetType) {
            return source == null ? null : write.apply(type.cast(source));
        }
    }
}
