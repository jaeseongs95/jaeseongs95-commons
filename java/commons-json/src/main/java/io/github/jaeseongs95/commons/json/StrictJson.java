// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Objects;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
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
     * @param refuseCoercion refuses a value of another JSON type than the member's, where Jackson's defaults turn a number into a text, a text into a number or a boolean,
     *     a fraction into an integer, a number into an enum constant and a blank text into no value
     */
    public record Strictness(boolean refuseUnknownProperties, boolean refuseDuplicateKeys, boolean refuseCoercion) {
        /** All three refusals: for a document whose record is what states its members and their types. */
        public static final Strictness ALL = new Strictness(true, true, true);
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
        if (strictness.refuseCoercion()) {
            refuseCoercion(builder);
        }
        return builder.build();
    }

    private static void refuseCoercion(JsonMapper.Builder builder) {
        builder.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .withCoercionConfig(LogicalType.Textual, text -> text.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail).setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .withCoercionConfig(LogicalType.Enum, name -> name.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail))
                // A text of white space alone would still read as a value that is not there.
                .withCoercionConfig(LogicalType.Integer, integer -> integer.setAcceptBlankAsEmpty(false))
                .withCoercionConfig(LogicalType.Float, number -> number.setAcceptBlankAsEmpty(false))
                .withCoercionConfig(LogicalType.Boolean, flag -> flag.setAcceptBlankAsEmpty(false))
                .withCoercionConfig(LogicalType.DateTime, dt -> dt
                        .setAcceptBlankAsEmpty(false)
                        .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail));
    }
}
