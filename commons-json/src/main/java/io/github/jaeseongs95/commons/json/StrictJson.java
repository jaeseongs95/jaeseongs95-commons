// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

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
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class StrictJson {
    /** A mapper with the settings of {@code mapper} that converts no scalar into another type. It is made once by whoever binds with it: a mapper keeps what it learned about a type. */
    public static JsonMapper of(JsonMapper mapper) {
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
                .build();
    }
}
