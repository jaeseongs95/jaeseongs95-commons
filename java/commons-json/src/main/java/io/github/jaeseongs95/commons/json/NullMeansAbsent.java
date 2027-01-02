// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Patch;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a member as a {@link Patch}: a value is {@link Patch#set set}, read as the type argument of the {@code Patch} under the settings of the mapper (an empty text is a
 * value like any other), and a member that is missing or written as a JSON {@code null} is {@link Patch#absent absent}. For an input that cannot tell the two apart, so
 * that no member can be cleared by {@code null}. Named on the member:
 * {@code @JsonDeserialize(using = NullMeansAbsent.class) Patch<String> title}.
 */
public final class NullMeansAbsent extends ValueDeserializer<Patch<?>> {
    /** The type of the value, {@code null} until Jackson has said which member is read. */
    private final @Nullable JavaType valueType;

    /** The deserializer as Jackson creates it; {@link #createContextual} gives the one for a member. */
    public NullMeansAbsent() {
        this.valueType = null;
    }

    private NullMeansAbsent(JavaType valueType) {
        this.valueType = valueType;
    }

    @Override
    public ValueDeserializer<?> createContextual(DeserializationContext context, @Nullable BeanProperty property) {
        JavaType patch = Objects.requireNonNull(context.getContextualType(), "the type that is read");
        return new NullMeansAbsent(patch.containedTypeOrUnknown(0));
    }

    @Override
    public Patch<?> deserialize(JsonParser parser, DeserializationContext context) {
        return Patch.set(context.readValue(parser, Objects.requireNonNull(valueType, "the type of the value")));
    }

    /** A JSON {@code null} counts as not given. */
    @Override
    public Object getNullValue(DeserializationContext context) {
        return Patch.absent();
    }

    /** A member that is not in the input is not given. */
    @Override
    public Object getAbsentValue(DeserializationContext context) {
        return Patch.absent();
    }
}
