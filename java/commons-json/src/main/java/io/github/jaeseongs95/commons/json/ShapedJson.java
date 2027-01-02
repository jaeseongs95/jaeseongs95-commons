// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

/** Tells a JSON document of another shape than the expected one, which a program can pass over, from bytes that are no JSON, which it cannot. */
public final class ShapedJson {

    private ShapedJson() {
    }

    /**
     * Binds one document. Whether text after the first value is an error is the setting of the mapper ({@code FAIL_ON_TRAILING_TOKENS}).
     *
     * @param <T> the type
     * @param mapper the mapper that binds
     * @param json the bytes
     * @param type the expected shape
     * @return the value, or {@code null} when the bytes are one valid JSON value of another shape, the value {@code null} or nothing at all
     * @throws JacksonException when the bytes are not one valid JSON document
     */
    public static <T> @Nullable T read(JsonMapper mapper, byte[] json, Class<T> type) throws JacksonException {
        try {
            return mapper.readValue(json, type);
        } catch (DatabindException notThisShape) {
            if (isOneDocument(mapper, json)) {
                System.getLogger(ShapedJson.class.getName()).log(System.Logger.Level.DEBUG, "the JSON document is not of the expected shape", notThisShape);
                return null;
            }
            throw notThisShape;
        }
    }

    /** Whether the bytes are exactly one valid JSON value or nothing, checked token by token without a tree. */
    private static boolean isOneDocument(JsonMapper mapper, byte[] json) {
        try (JsonParser parser = mapper.createParser(json)) {
            if (parser.nextToken() == null) {
                return true;
            }
            parser.skipChildren();
            return parser.nextToken() == null;
        }
    }
}
