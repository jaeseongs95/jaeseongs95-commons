// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import java.util.Objects;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Rewrites a single field of a stored JSON object document while preserving sibling field order and
 * exact decimal text. Builds an order-preserving {@link JsonMapper} configured with
 * {@link DeserializationFeature#USE_BIG_DECIMAL_FOR_FLOATS} and disabled
 * {@link JsonNodeFeature#STRIP_TRAILING_BIGDECIMAL_ZEROES}.
 */
public final class JsonRecords {
    private final JsonMapper mapper;

    /**
     * Creates a JSON record editor based on {@code context}.
     *
     * @param context the application's {@code JsonMapper}; this class adds decimal-text-preserving settings
     */
    public JsonRecords(JsonMapper context) {
        this.mapper = context.rebuild()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
                .build();
    }

    /**
     * Returns the document with {@code field} set to the string {@code value}.
     *
     * @param json the JSON object document
     * @param field the field name to set
     * @param value the text value (or {@code null} to write JSON {@code null})
     * @return the updated JSON object document
     * @throws NullPointerException if {@code field} is {@code null}
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withText(String json, String field, @Nullable String value) {
        Objects.requireNonNull(field, "field");
        ObjectNode root = readObject(json);
        root.put(field, value);
        return mapper.writeValueAsString(root);
    }

    /**
     * Returns the document with {@code field} set to {@code value.name()}.
     *
     * @param json the JSON object document
     * @param field the field name to set
     * @param value the enum constant whose name is stored
     * @return the updated JSON object document
     * @throws NullPointerException if {@code field} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withEnum(String json, String field, Enum<?> value) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(value, "value");
        ObjectNode root = readObject(json);
        root.put(field, value.name());
        return mapper.writeValueAsString(root);
    }

    /**
     * Returns the document with {@code field} set to the 64-bit integer {@code value}.
     *
     * @param json the JSON object document
     * @param field the field name to set
     * @param value the integer value
     * @return the updated JSON object document
     * @throws NullPointerException if {@code field} is {@code null}
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withLong(String json, String field, long value) {
        Objects.requireNonNull(field, "field");
        ObjectNode root = readObject(json);
        root.put(field, value);
        return mapper.writeValueAsString(root);
    }

    /**
     * Returns the document with {@code field} set to the boolean {@code value}.
     *
     * @param json the JSON object document
     * @param field the field name to set
     * @param value the boolean value
     * @return the updated JSON object document
     * @throws NullPointerException if {@code field} is {@code null}
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withBoolean(String json, String field, boolean value) {
        Objects.requireNonNull(field, "field");
        ObjectNode root = readObject(json);
        root.put(field, value);
        return mapper.writeValueAsString(root);
    }

    private ObjectNode readObject(@Nullable String json) {
        if (json == null) {
            throw new IllegalArgumentException("JSON document must not be null.");
        }
        JsonNode root = mapper.readTree(json);
        if (!(root instanceof ObjectNode object)) {
            throw new IllegalArgumentException("JSON document must be a JSON object.");
        }
        return object;
    }
}
