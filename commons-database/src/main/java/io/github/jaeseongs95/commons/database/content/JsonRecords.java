// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.content;

import tools.jackson.databind.DeserializationFeature;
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

    /** @param context the application's {@code JsonMapper} bean; this class only adds the two settings that keep number text */
    public JsonRecords(JsonMapper context) {
        this.mapper = context.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();
    }

    /** The document with {@code field} set to the text {@code value}. */
    public String withText(String json, String field, String value) {
        ObjectNode root = (ObjectNode) mapper.readTree(json);
        root.put(field, value);
        return mapper.writeValueAsString(root);
    }

    /** Replaces the {@code state} field with an enum constant, written the way Jackson writes an enum: by name. */
    public String withState(String json, Enum<?> state) {
        ObjectNode root = (ObjectNode) mapper.readTree(json);
        root.set("state", mapper.valueToTree(state));
        return mapper.writeValueAsString(root);
    }

    /** The document with its {@code revision} field set to {@code revision}. */
    public String withRevision(String json, long revision) {
        ObjectNode root = (ObjectNode) mapper.readTree(json);
        root.put("revision", revision);
        return mapper.writeValueAsString(root);
    }
}
