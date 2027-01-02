// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a JSON string as text and anything else (number, boolean, object, array) as {@code null}, without failing, so that a field of the wrong type counts as absent. A JSON
 * {@code null} never reaches it; Jackson binds that to {@code null} itself. Named with {@code @JsonDeserialize(using = LenientTextDeserializer.class)}.
 */
public final class LenientTextDeserializer extends ValueDeserializer<String> {

    /** Creates the deserializer, which Jackson does. */
    public LenientTextDeserializer() {
    }

    @Override
    public @Nullable String deserialize(JsonParser parser, DeserializationContext context) {
        if (parser.currentToken() == JsonToken.VALUE_STRING) {
            return parser.getString();
        }
        parser.skipChildren();
        return null;
    }
}
