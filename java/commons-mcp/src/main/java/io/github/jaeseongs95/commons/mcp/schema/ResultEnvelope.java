// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.schema;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The shape that the application gives to its tool results: the arguments with which a caller narrows a result, and the object that the output of every tool is
 * wrapped in.
 *
 * @param fieldsArgument the argument that names the fields of the answer to keep
 * @param structuredOnlyArgument the argument that asks for the structured content alone
 * @param properties the schema of each property of the envelope, in order; the entry of {@code dataProperty} is replaced by the output schema of the tool
 * @param dataProperty the property that holds the output of the tool
 * @param required the properties that every answer has
 */
public record ResultEnvelope(String fieldsArgument, String structuredOnlyArgument, Map<String, Object> properties, String dataProperty, List<String> required) {

    /**
     * Keeps its own copies.
     *
     * @throws IllegalArgumentException when {@code properties} has no {@code dataProperty}
     */
    public ResultEnvelope {
        Objects.requireNonNull(fieldsArgument, "fieldsArgument");
        Objects.requireNonNull(structuredOnlyArgument, "structuredOnlyArgument");
        properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        required = List.copyOf(required);
        if (!properties.containsKey(dataProperty)) {
            throw new IllegalArgumentException("the envelope has no property " + dataProperty);
        }
    }

    /**
     * The envelope {@code {schemaVersion, ok, data, error}}, where {@code error} is {@code {code, message, details, issues[{path, reason, allowed}]}} and
     * {@code schemaVersion} and {@code ok} are always there.
     *
     * @param fieldsArgument the argument that names the fields of the answer to keep
     * @param structuredOnlyArgument the argument that asks for the structured content alone
     * @return the envelope
     */
    public static ResultEnvelope standard(String fieldsArgument, String structuredOnlyArgument) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("path", Map.of("type", "string"));
        issue.put("reason", Map.of("type", "string"));
        issue.put("allowed", Map.of("type", "array", "items", Map.of("type", "string")));

        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", Map.of("type", "string"));
        error.put("message", Map.of("type", "string"));
        error.put("details", Map.of("type", "object"));
        error.put("issues", Map.of("type", "array", "items", closed(issue)));

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("schemaVersion", Map.of("type", "string"));
        envelope.put("ok", Map.of("type", "boolean"));
        envelope.put("data", Map.of());
        envelope.put("error", closed(error));
        return new ResultEnvelope(fieldsArgument, structuredOnlyArgument, envelope, "data", List.of("schemaVersion", "ok"));
    }

    private static Map<String, Object> closed(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("additionalProperties", Boolean.FALSE);
        schema.put("properties", properties);
        return schema;
    }
}
