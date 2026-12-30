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
 * Rewriting one field of a stored JSON document. The shape of such a document is not the store's, so no record can describe it, and Jackson's tree is the API for JSON whose
 * structure is not known at compile time. The document is parsed into an order-preserving tree with exact decimals (the application's mapper, rebuilt with those two
 * settings). One field is replaced in place and the tree is written back, so the other fields keep their order and their number text.
 */
public final class JsonRecords {
    private final JsonMapper mapper;

    /**
     * Creates a JSON record editor based on {@code context}.
     *
     * @param context the application's {@code JsonMapper} bean; this class only adds the two settings that keep number text
     */
    public JsonRecords(JsonMapper context) {
        this.mapper = context.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();
    }

    /**
     * The document with {@code field} set to the text {@code value}.
     *
     * @param json the JSON object document
     * @param field the field name to set
     * @param value the text value
     * @return the updated JSON object document
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withText(String json, String field, String value) {
        ObjectNode root = readObject(json);
        root.put(field, value);
        return mapper.writeValueAsString(root);
    }

    /**
     * Replaces the {@code state} field with the enum constant's {@link Enum#name()}.
     *
     * @param json the JSON object document
     * @param state the enum state
     * @return the updated JSON object document
     * @throws NullPointerException if {@code state} is {@code null}
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withState(String json, Enum<?> state) {
        Objects.requireNonNull(state, "state");
        ObjectNode root = readObject(json);
        root.put("state", state.name());
        return mapper.writeValueAsString(root);
    }

    /**
     * The document with its {@code revision} field set to {@code revision}.
     *
     * @param json the JSON object document
     * @param revision the revision number
     * @return the updated JSON object document
     * @throws IllegalArgumentException if {@code json} is {@code null} or does not parse to a JSON object
     */
    public String withRevision(String json, long revision) {
        ObjectNode root = readObject(json);
        root.put("revision", revision);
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
