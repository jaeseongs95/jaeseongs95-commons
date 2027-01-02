// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.io.Serial;
import java.util.Calendar;
import java.util.Date;
import java.util.Objects;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.deser.ValueDeserializerModifier;
import tools.jackson.databind.deser.std.DelegatingDeserializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.type.LogicalType;

/** A mapper that refuses what Jackson's defaults accept and change or drop; each kind of refusal is chosen on its own ({@link Strictness}). */
public final class StrictJson {
    private StrictJson() {
    }

    /**
     * What is refused. A {@code false} adds nothing: the mapper keeps what its base does, so a document is never accepted that the base refuses
     * ({@link Json#MAPPER} already refuses duplicate names).
     *
     * @param refuseUnknownProperties refuses a member that the bound type has no property for, and one that the type ignores
     * @param refuseDuplicateKeys refuses an object that has one name twice
     * @param refuseScalarConversion refuses what Jackson counts as the coercion of a scalar: a text where a number or a boolean is expected, and a fraction where an
     *     integer is expected
     * @param refuseOtherTypes refuses the other values of another JSON type than the member's, which Jackson's defaults take: a number or a boolean into a text, a number
     *     into an enum constant and a blank text into no value; a {@code java.time} value, a {@link Date} and a {@link Calendar} are read from a JSON text alone, as
     *     Jackson takes a number for a timestamp whatever its coercion settings say
     */
    public record Strictness(boolean refuseUnknownProperties, boolean refuseDuplicateKeys, boolean refuseScalarConversion, boolean refuseOtherTypes) {
        /** All four refusals: for a document whose record is what states its members and their types. */
        public static final Strictness ALL = new Strictness(true, true, true, true);
    }

    /**
     * Builds a mapper that inherits the settings of {@code mapper} and adds the refusals of {@code strictness}. It should be created once per caller because a mapper
     * caches type metadata.
     *
     * @param mapper the base mapper to rebuild
     * @param strictness what is refused
     * @return a new {@link JsonMapper}
     * @throws NullPointerException when {@code mapper} or {@code strictness} is {@code null}
     */
    public static JsonMapper of(JsonMapper mapper, Strictness strictness) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(strictness, "strictness");
        JsonMapper.Builder builder = mapper.rebuild();
        if (strictness.refuseUnknownProperties()) {
            builder.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_IGNORED_PROPERTIES);
        }
        if (strictness.refuseDuplicateKeys()) {
            builder.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
        }
        if (strictness.refuseScalarConversion()) {
            builder.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).disable(MapperFeature.ALLOW_COERCION_OF_SCALARS);
        }
        if (strictness.refuseOtherTypes()) {
            refuseOtherTypes(builder);
        }
        return builder.build();
    }

    private static void refuseOtherTypes(JsonMapper.Builder builder) {
        builder.withCoercionConfig(LogicalType.Textual, text -> text.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail).setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .withCoercionConfig(LogicalType.Enum, name -> name.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail))
                // A text of white space alone would still read as a value that is not there.
                .withCoercionConfig(LogicalType.Integer, integer -> integer.setAcceptBlankAsEmpty(false))
                .withCoercionConfig(LogicalType.Float, number -> number.setAcceptBlankAsEmpty(false))
                .withCoercionConfig(LogicalType.Boolean, flag -> flag.setAcceptBlankAsEmpty(false))
                .withCoercionConfig(LogicalType.DateTime, dt -> dt
                        .setAcceptBlankAsEmpty(false)
                        .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                // The date and time deserializers read a number token without asking the coercion settings.
                .addModule(new SimpleModule().setDeserializerModifier(new TextOnlyTimes()));
    }

    /** Puts every deserializer of a date or time behind {@link TextOnly}. */
    private static final class TextOnlyTimes extends ValueDeserializerModifier {
        @Serial
        private static final long serialVersionUID = 1L;

        @Override
        public ValueDeserializer<?> modifyDeserializer(DeserializationConfig config, BeanDescription.Supplier bean, ValueDeserializer<?> deserializer) {
            return guard(bean.getBeanClass(), deserializer);
        }

        @Override
        public ValueDeserializer<?> modifyEnumDeserializer(DeserializationConfig config, JavaType type, BeanDescription.Supplier bean, ValueDeserializer<?> deserializer) {
            return guard(type.getRawClass(), deserializer);
        }

        private static ValueDeserializer<?> guard(Class<?> type, ValueDeserializer<?> deserializer) {
            boolean time = type.getName().startsWith("java.time.") || Date.class.isAssignableFrom(type) || Calendar.class.isAssignableFrom(type);
            return time ? new TextOnly(deserializer) : deserializer;
        }
    }

    /** Hands a JSON text to the deserializer it wraps and refuses every other token. */
    private static final class TextOnly extends DelegatingDeserializer {
        TextOnly(ValueDeserializer<?> delegate) {
            super(delegate);
        }

        @Override
        protected ValueDeserializer<?> newDelegatingInstance(ValueDeserializer<?> delegate) {
            return new TextOnly(delegate);
        }

        @Override
        public Object deserialize(JsonParser parser, DeserializationContext context) {
            requireText(parser, context);
            return super.deserialize(parser, context);
        }

        @Override
        public Object deserialize(JsonParser parser, DeserializationContext context, Object intoValue) {
            requireText(parser, context);
            return super.deserialize(parser, context, intoValue);
        }

        private void requireText(JsonParser parser, DeserializationContext context) {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                context.reportInputMismatch(this, "a date or time is read from a JSON string only");
            }
        }
    }
}
