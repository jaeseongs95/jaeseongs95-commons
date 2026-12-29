// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Objects;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/**
 * How a document is bound when its record is what states the types of its members: a value of another JSON type is refused, where Jackson's defaults turn a number into a text, a text
 * into a number or a boolean, and a fraction into an integer.
 */
public final class StrictJson {
    private StrictJson() {
    }

    /**
     * Builds a mapper inheriting the settings of {@code mapper} that refuses scalar and date/time coercions across JSON types.
     * It should be created once per caller because a mapper caches type metadata.
     *
     * @param mapper the base mapper to rebuild
     * @return a new {@link JsonMapper} with strict scalar and date/time coercion rules
     * @throws NullPointerException when {@code mapper} is {@code null}
     */
    public static JsonMapper of(JsonMapper mapper) {
        Objects.requireNonNull(mapper, "mapper");
        return mapper.rebuild()
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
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
                        .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail))
                .build();
    }
}
