// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;

import io.github.jaeseongs95.commons.base.FrozenValues;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.deser.jdk.UntypedObjectDeserializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/**
 * Deeply freezes JSON-compatible values, converting mutable Jackson trees ({@link JsonNode}) into unmodifiable maps, lists and scalars
 * so callers cannot mutate snapshots through either original references or returned values. The freezing is {@link FrozenValues}'s, with its limits;
 * only the reading of a tree is here.
 */
public final class ImmutableJson {
    /** Jackson's own conversion of a tree to maps, lists and scalars, with one difference: bytes stay what they are in JSON, a base64 text. */
    private static final JsonMapper PLAIN_VALUES = JsonMapper.builder().addModule(new SimpleModule().addDeserializer(Object.class, new UntypedObjectDeserializer((JavaType) null, null) {
        @Override
        public Object deserialize(JsonParser parser, DeserializationContext context) {
            Object value = super.deserialize(parser, context);
            return value instanceof byte[] bytes ? context.getBase64Variant().encode(bytes) : value;
        }
    })).build();

    private ImmutableJson() {
    }

    /**
     * Deeply freezes {@code value}, converting {@link JsonNode} trees and mutable JDK containers into immutable structures.
     *
     * @param value the value to freeze, or {@code null}
     * @return the deeply unmodifiable snapshot, or {@code null} when {@code value} is {@code null} or a missing node
     * @throws IllegalArgumentException as {@link FrozenValues#freeze(Object)} says
     */
    public static @Nullable Object freeze(@Nullable Object value) {
        return FrozenValues.freeze(value, ImmutableJson::unwrapJsonNode);
    }

    /**
     * Deeply freezes a string-keyed map, preserving {@code null} input as {@code null}, entry insertion order and {@code null} values.
     *
     * @param values the map to freeze, or {@code null}
     * @return an unmodifiable deep snapshot of {@code values}, or {@code null} when {@code values} is {@code null}
     * @throws IllegalArgumentException as {@link FrozenValues#freeze(Object)} says
     */
    public static @Nullable Map<String, @Nullable Object> freezeMap(@Nullable Map<String, ?> values) {
        return FrozenValues.freezeMap(values, ImmutableJson::unwrapJsonNode);
    }

    private static @Nullable Object unwrapJsonNode(@Nullable Object value) {
        if (!(value instanceof JsonNode node)) {
            return value;
        }
        if (node.isMissingNode()) {
            return null;
        }
        requireShallow(node);
        return PLAIN_VALUES.treeToValue(node, Object.class);
    }

    /**
     * Refuses a tree nested deeper than {@link FrozenValues} takes, before Jackson walks it by recursion: a tree that code built has no such limit and would end the call with a
     * {@link StackOverflowError}. This walk keeps its own stack.
     */
    private static void requireShallow(JsonNode tree) {
        record Level(JsonNode node, int depth) {
        }
        Deque<Level> open = new ArrayDeque<>();
        open.push(new Level(tree, 0));
        while (!open.isEmpty()) {
            Level level = open.pop();
            if (level.depth() > FrozenValues.DEFAULT_MAX_DEPTH) {
                throw new IllegalArgumentException("A value nested deeper than " + FrozenValues.DEFAULT_MAX_DEPTH + " cannot be frozen");
            }
            for (JsonNode child : level.node()) {
                open.push(new Level(child, level.depth() + 1));
            }
        }
    }
}
