// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.base.SecretValue;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Sorted-key JSON without spaces, the byte form signatures and digests are made over. Jackson's writer is not used because the bytes are
 * fixed by this specification: control characters as lower-case {@code \}{@code u00xx}, numbers in the shortest
 * form of ECMA-262 Number::toString.
 */
public final class CanonicalJson {
    private CanonicalJson() {
    }

    /**
     * Serializes a JSON node into its canonical text form.
     *
     * @param value the JSON value to serialize
     * @return the canonical JSON representation of {@code value}
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} contains a non-finite number or a node that is not a JSON value
     */
    public static String of(JsonNode value) {
        Objects.requireNonNull(value, "value");
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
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
     * when {@code document} is an {@link ObjectNode} without mutating {@code document}.
     *
     * @param document the JSON value to authenticate
     * @param key the non-empty HMAC key bytes
     * @param excludedFields top-level field names to omit when {@code document} is an object node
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
        if (document instanceof ObjectNode objectNode) {
            return hmacSha256(objectNode, key, excludedFields);
        }
        if (excludedFields.length > 0) {
            throw new IllegalArgumentException("excludedFields requires an ObjectNode");
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Digests.hmacSha256(key, of(document).getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Computes the HMAC-SHA256 of the canonical form of {@code document} (encoded as base64url without padding), optionally excluding top-level fields
     * without mutating {@code document}.
     *
     * @param document the JSON object to authenticate
     * @param key the non-empty HMAC key bytes
     * @param excludedFields top-level field names to omit from the canonical representation
     * @return the base64url-encoded HMAC-SHA256 tag without padding
     * @throws NullPointerException when {@code document}, {@code key}, {@code excludedFields}, or any element of {@code excludedFields} is {@code null}
     * @throws IllegalArgumentException when {@code key} is empty or {@code document} cannot be serialized canonically
     */
    public static String hmacSha256(ObjectNode document, byte[] key, String... excludedFields) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(excludedFields, "excludedFields");
        for (String field : excludedFields) {
            Objects.requireNonNull(field, "excludedFields element");
        }
        ObjectNode target = document;
        if (excludedFields.length > 0) {
            target = document.deepCopy();
            for (String field : excludedFields) {
                target.remove(field);
            }
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Digests.hmacSha256(key, of(target).getBytes(StandardCharsets.UTF_8)));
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

    private static void write(JsonNode node, StringBuilder out) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>(node.propertyNames());
            Collections.sort(names);
            out.append('{');
            String separator = "";
            for (String name : names) {
                out.append(separator);
                quote(name, out);
                out.append(':');
                write(node.get(name), out);
                separator = ",";
            }
            out.append('}');
        } else if (node.isArray()) {
            out.append('[');
            String separator = "";
            for (JsonNode item : node) {
                out.append(separator);
                write(item, out);
                separator = ",";
            }
            out.append(']');
        } else if (node.isString()) {
            quote(node.asString(), out);
        } else if (node.isNumber()) {
            if (node.isFloatingPointNumber() && !Double.isFinite(node.doubleValue())) {
                throw new IllegalArgumentException("non-finite number");
            }
            out.append(number(node.decimalValue()));
        } else if (node.isBoolean()) {
            out.append(node.asBoolean());
        } else if (node.isNull()) {
            out.append("null");
        } else {
            throw new IllegalArgumentException("Value cannot be serialized canonically");
        }
    }

    /**
     * Formats a number using ECMAScript {@code Number::toString} semantics (ECMA-262): integers past 2^53 round to the nearest IEEE-754 double.
     *
     * @param value the decimal number to format
     * @return the canonical ECMAScript string representation of {@code value}
     * @throws NullPointerException when {@code value} is {@code null}
     * @throws IllegalArgumentException when {@code value} converts to a non-finite double
     */
    public static String number(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        double number = value.doubleValue();
        if (Double.isNaN(number) || Double.isInfinite(number)) {
            throw new IllegalArgumentException("non-finite number");
        }
        if (number == 0) {
            return "0";
        }
        BigDecimal shortest = new BigDecimal(Double.toString(Math.abs(number))).stripTrailingZeros();
        // Double.toString always writes two digits and picks the closer two-digit decimal; Number::toString takes one digit when one identifies the value (5e-324, not 4.9e-324).
        BigDecimal oneDigit = shortest.round(new MathContext(1, RoundingMode.HALF_EVEN));
        if (shortest.precision() == 2 && oneDigit.doubleValue() == Math.abs(number)) {
            shortest = oneDigit.stripTrailingZeros();
        }
        int digits = shortest.precision();
        int exponent = shortest.precision() - shortest.scale(); // n in 10^(n-1) <= v < 10^n
        String text = shortest.unscaledValue().toString();
        StringBuilder out = new StringBuilder(number < 0 ? "-" : "");
        if (digits <= exponent && exponent <= 21) {
            out.append(text).repeat('0', exponent - digits);
        } else if (0 < exponent && exponent <= 21) {
            out.append(text, 0, exponent).append('.').append(text, exponent, digits);
        } else if (-6 < exponent && exponent <= 0) {
            out.append("0.").repeat('0', -exponent).append(text);
        } else {
            int e = exponent - 1;
            out.append(text.charAt(0));
            if (digits > 1) {
                out.append('.').append(text, 1, digits);
            }
            out.append('e').append(e < 0 ? '-' : '+').append(Math.abs(e));
        }
        return out.toString();
    }

    private static void quote(String text, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    boolean lone = Character.isSurrogate(c) && !(Character.isHighSurrogate(c) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1)))
                            && !(Character.isLowSurrogate(c) && i > 0 && Character.isHighSurrogate(text.charAt(i - 1)));
                    if (c < 0x20 || lone) {
                        out.append("\\u").append(HexFormat.of().toHexDigits(c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
