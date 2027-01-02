// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * The path of a place of a tool's input schema: property names separated by dots, an array item is the name followed by {@code []}. A place that only one variant of
 * a union holds names that variant after the union as {@code {key=name}}, its type key and the name of the variant: {@code ops[]{op=move}.kind} is the
 * {@code kind} of the {@code move} operations only, never the {@code kind} of another operation.
 */
public final class SlotPath {

    private SlotPath() {
    }

    /**
     * One step of a path.
     *
     * @param name the property
     * @param item whether the step goes into the items of an array
     * @param typeKey the key that names the variant of a union, or {@code null}
     * @param typeName the name of the variant that is selected, or {@code null}
     */
    public record Segment(String name, boolean item, @Nullable String typeKey, @Nullable String typeName) {

        /**
         * Whether this step keeps only the variant of the union that its type key names.
         *
         * @return whether it does
         */
        public boolean selectsVariant() {
            return typeKey != null;
        }

        /**
         * Whether a value of the variant named {@code variantName} is one that the step selects: always true for a step that selects none.
         *
         * @param variantName the variant of the value, or {@code null} for a value that is no variant
         * @return whether it is
         */
        public boolean selects(@Nullable String variantName) {
            return !selectsVariant() || Objects.equals(typeName, variantName);
        }
    }

    /**
     * The path of the union at {@code path} narrowed to the variant whose type key {@code key} is {@code name}.
     *
     * @param path the path of the union
     * @param key the type key
     * @param name the name of the variant
     * @return the narrowed path
     */
    public static String variant(String path, String key, String name) {
        return path + "{" + key + "=" + name + "}";
    }

    /**
     * The steps of the path.
     *
     * @param path a path
     * @return its steps
     * @throws IllegalArgumentException when a variant step is not of the form {@code name{key=value}}
     */
    public static List<Segment> parse(String path) {
        List<Segment> segments = new ArrayList<>();
        for (String text : path.split("\\.", -1)) {
            String property = text;
            String key = null;
            String name = null;
            int open = text.indexOf('{');
            if (open >= 0) {
                int equals = text.indexOf('=', open);
                if (!text.endsWith("}") || equals < 0) {
                    throw new IllegalArgumentException("not a variant step: " + text);
                }
                property = text.substring(0, open);
                key = text.substring(open + 1, equals);
                name = text.substring(equals + 1, text.length() - 1);
            }
            boolean item = property.endsWith("[]");
            segments.add(new Segment(item ? property.substring(0, property.length() - 2) : property, item, key, name));
        }
        return List.copyOf(segments);
    }
}
