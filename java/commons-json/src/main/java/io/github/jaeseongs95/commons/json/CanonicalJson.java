// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.github.jaeseongs95.commons.base.CanonicalText;
import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.base.SecretValue;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@link CanonicalText} of a Jackson tree: sorted-key JSON without spaces, the byte form signatures and digests are made over. Jackson's writer is not used because the bytes are
 * fixed by RFC 8785; the text of a string and of a number is written in the one place, {@link CanonicalText}, whose refusals and options hold here too.
 */
public final class CanonicalJson {
    private CanonicalJson() {
    }

    /**
     * Serializes a JSON node into its canonical text form under {@link CanonicalText.Options#STRICT}.
     *
     * @param value the JSON value to serialize
     * @return the canonical JSON representation of {@code value}
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} contains a number or a string that has no canonical text, is nested too deep or holds a node that is not a JSON value
     */
    public static String of(JsonNode value) {
        return of(value, CanonicalText.Options.STRICT);
    }

    /**
     * Serializes a JSON node into its canonical text form under the given options.
     *
     * @param value the JSON value to serialize
     * @param options how it is written
     * @return the canonical JSON representation of {@code value}
     * @throws NullPointerException when {@code value} or {@code options} is {@code null}
     * @throws IllegalArgumentException when {@code value} cannot be serialized canonically under {@code options}
     */
    public static String of(JsonNode value, CanonicalText.Options options) {
        Objects.requireNonNull(value, "value");
        return CanonicalText.of(value, options, CanonicalJson::view);
    }

    /**
     * Computes {@code sha256:} followed by the lower-case hex SHA-256 digest of the canonical form.
     *
     * @param value the JSON value to digest
     * @return the prefixed SHA-256 digest of {@code value}
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} cannot be serialized canonically
     */
    public static String digest(JsonNode value) {
        return "sha256:" + digestHex(value);
    }

    /**
     * Computes the lower-case hex SHA-256 digest (without prefix) of the canonical form of {@code value}.
     *
     * @param value the JSON value to digest
     * @return the unprefixed lower-case hex SHA-256 digest of {@code value}
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} cannot be serialized canonically
     */
    public static String digestHex(JsonNode value) {
        return Digests.sha256Hex(of(value));
    }

    /**
     * Computes the HMAC-SHA256 of the canonical form of {@code document} (encoded as base64url without padding), optionally excluding top-level fields
     * when {@code document} is an object.
     *
     * @param document the JSON value to authenticate
     * @param key the non-empty HMAC key bytes
     * @param excludedFields top-level field names to omit when {@code document} is an object
     * @return the base64url-encoded HMAC-SHA256 tag without padding
     * @throws NullPointerException when {@code document}, {@code key}, {@code excludedFields}, or any element of {@code excludedFields} is {@code null}
     * @throws IllegalArgumentException when {@code key} is empty, {@code excludedFields} is non-empty for a non-object node, or {@code document} cannot be serialized canonically
     */
    public static String hmacSha256(JsonNode document, byte[] key, String... excludedFields) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(excludedFields, "excludedFields");
        for (String field : excludedFields) {
            Objects.requireNonNull(field, "excludedFields element");
        }
        if (excludedFields.length > 0 && !document.isObject()) {
            throw new IllegalArgumentException("excludedFields requires an ObjectNode");
        }
        CanonicalText.Options strict = CanonicalText.Options.STRICT;
        String text = of(document, new CanonicalText.Options(strict.maxDepth(), strict.omitNullMembers(), Set.copyOf(List.of(excludedFields)), strict.numbers()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Digests.hmacSha256(key, text.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Computes the HMAC-SHA256 of the canonical form of {@code document} under a base64url-encoded key stored in a {@link SecretValue},
     * optionally excluding top-level fields without mutating {@code document}. The decoded key lives only for this call and is cleared before returning.
     *
     * @param document the JSON object to authenticate
     * @param encodedKey the secret holding the base64url-encoded HMAC key
     * @param excludedFields top-level field names to omit from the canonical representation
     * @return the base64url-encoded HMAC-SHA256 tag without padding
     * @throws NullPointerException when {@code document}, {@code encodedKey}, {@code excludedFields}, or any element of {@code excludedFields} is {@code null}
     * @throws IllegalStateException when {@code encodedKey} has been destroyed
     * @throws IllegalArgumentException when {@code encodedKey} is not valid base64url, decodes to empty bytes, or {@code document} cannot be serialized canonically
     */
    public static String hmacSha256(ObjectNode document, SecretValue encodedKey, String... excludedFields) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(encodedKey, "encodedKey");
        Objects.requireNonNull(excludedFields, "excludedFields");
        for (String field : excludedFields) {
            Objects.requireNonNull(field, "excludedFields element");
        }
        byte[] encoded = encodedKey.revealBytes();
        byte[] key;
        try {
            key = Base64.getUrlDecoder().decode(encoded);
        } finally {
            SecretValue.clear(encoded);
        }
        try {
            return hmacSha256(document, key, excludedFields);
        } finally {
            SecretValue.clear(key);
        }
    }

    /** One level of a tree as {@link CanonicalText} reads it; the members and elements stay nodes until it asks for them. */
    private static @Nullable Object view(@Nullable Object value) {
        if (!(value instanceof JsonNode node)) {
            return value;
        }
        if (node.isObject()) {
            Map<String, JsonNode> members = LinkedHashMap.newLinkedHashMap(node.size());
            for (String name : node.propertyNames()) {
                members.put(name, node.get(name));
            }
            return members;
        }
        if (node.isArray()) {
            List<JsonNode> elements = new ArrayList<>(node.size());
            for (JsonNode element : node) {
                elements.add(element);
            }
            return elements;
        }
        if (node.isString()) {
            return node.asString();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isNull()) {
            return null;
        }
        throw new IllegalArgumentException("Value cannot be serialized canonically");
    }
}
