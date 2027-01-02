// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.schema;

import java.io.Serial;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;

/**
 * A JSON schema of a tool as the MCP SDK holds it (a nested map of keywords; the SDK's {@code Tool} offers no other form) with the few edits a server makes: close
 * every object, restrict a property to a list of values, name examples, set a description, resolve the descriptions, add the result options, wrap the output in
 * the envelope of the application and allow null in an output. The map form is confined to this class and {@link LiveSchema}.
 *
 * <p>A property is addressed by a {@link SlotPath}. A property that is a {@code $ref} into {@code $defs} is followed to its definition.
 *
 * <p><b>Why the schema is edited here.</b> The schema generators of the Java MCP stack make the schema of a tool once with a fixed set of keywords and offer no hook
 * for values that change while the server runs, for closed objects or for an envelope around the output; the SDK takes a tool definition as given.
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class SchemaDocument {

    private static final String PROPERTIES = "properties";
    private static final String DESCRIPTION = "description";
    private static final String DEFS = "$defs";

    private final Map<String, Object> root;

    /**
     * A deep copy of the schema of the SDK, so the original (the base of later builds) is never edited.
     *
     * @param schema a schema
     * @return a document of its copy
     */
    public static SchemaDocument copyOf(Map<String, Object> schema) {
        return new SchemaDocument(copy(schema));
    }

    /**
     * The document as the SDK holds a schema.
     *
     * @return the map of the document
     */
    public Map<String, Object> toSdk() {
        return root;
    }

    /** No object accepts a key that its schema does not list; an object that already says what it accepts keeps it. */
    public void closeObjects() {
        close(root);
    }

    /**
     * Restricts the property to the values; no values leaves it as it is.
     *
     * @param path the {@link SlotPath} of the property
     * @param values the allowed values
     */
    public void restrict(String path, List<String> values) {
        if (!values.isEmpty()) {
            nodes(path).forEach(node -> node.put("enum", new ArrayList<>(values)));
        }
    }

    /**
     * Names values of the property without closing it: {@code examples} is an annotation, so another value stays valid.
     *
     * @param path the {@link SlotPath} of the property
     * @param values the values
     */
    public void suggest(String path, List<String> values) {
        nodes(path).forEach(node -> node.put("examples", new ArrayList<>(values)));
    }

    /**
     * The description of the property.
     *
     * @param path the {@link SlotPath} of the property
     * @return its description
     */
    public Optional<String> description(String path) {
        return nodes(path).stream().findFirst().map(node -> node.get(DESCRIPTION)).filter(String.class::isInstance)
                .map(String.class::cast);
    }

    /**
     * Sets the description of the property.
     *
     * @param path the {@link SlotPath} of the property
     * @param text the description
     */
    public void describe(String path, String text) {
        nodes(path).forEach(node -> node.put(DESCRIPTION, text));
    }

    /**
     * Adds the two arguments with which a caller narrows a result.
     *
     * @param envelope names the arguments
     * @param fieldsDescription the description of the argument that names the fields
     * @param structuredDescription the description of the argument that asks for structured content alone
     */
    public void addResponseOptions(ResultEnvelope envelope, String fieldsDescription, String structuredDescription) {
        Map<String, Object> properties = Objects.requireNonNull(
                map(root.computeIfAbsent(PROPERTIES, ignored -> new SchemaNode())));
        properties.put(envelope.fieldsArgument(), copy(Map.of("type", "array", "minItems", 1,
                "items", Map.of("type", "string"), DESCRIPTION, fieldsDescription)));
        properties.put(envelope.structuredOnlyArgument(), copy(Map.of("type", "boolean", DESCRIPTION, structuredDescription)));
    }

    /**
     * Whether the output has the field of this dotted path.
     *
     * @param path a dotted path of names
     * @return whether it does
     */
    public boolean supportsField(String path) {
        String[] names = names(path);
        return supportedNames(names) == names.length;
    }

    /**
     * How many of the names, from the first, the answer can have one below the other: all of them from an object of free
     * keys on. One walk of the schema in a loop, so a path of any length costs its length and no stack.
     *
     * @param names the names of a path
     * @return the number of names that the schema has
     */
    public int supportedNames(String[] names) {
        Map<String, Object> node = root;
        int index = 0;
        while (index < names.length) {
            Map<String, Object> current = resolve(node);
            if (current.isEmpty()) {
                return names.length;
            }
            Map<String, Object> item = map(current.get("items"));
            if (item != null) {
                node = item;
                continue;
            }
            Map<String, Object> properties = map(current.get(PROPERTIES));
            Map<String, Object> field = properties == null ? null : map(properties.get(names[index]));
            if (field == null) {
                Object additional = current.get("additionalProperties");
                if (Boolean.TRUE.equals(additional) || "object".equals(current.get("type")) && properties == null
                        && additional == null) {
                    return names.length;
                }
                field = map(additional);
                if (field == null) {
                    return index;
                }
            }
            node = field;
            index++;
        }
        return index;
    }

    /**
     * The paths of the fields under {@code prefix} (empty: the whole answer), two levels deep, each written from the root.
     * The keys of a free map have no names in the schema and are not listed.
     *
     * @param prefix a dotted path, or empty
     * @return the paths of the fields
     */
    public List<String> fieldsBelow(String prefix) {
        Map<String, Object> node = root;
        for (String name : names(prefix)) {
            Map<String, Object> current = entry(node);
            Map<String, Object> properties = map(current.get(PROPERTIES));
            Map<String, Object> field = properties == null ? null : map(properties.get(name));
            node = field != null ? field : map(current.get("additionalProperties"));
            if (node == null) {
                return List.of();
            }
        }
        List<String> fields = new ArrayList<>();
        collect(node, prefix.isEmpty() ? "" : prefix + ".", 2, fields);
        return fields;
    }

    private static String[] names(String path) {
        return path.isEmpty() ? new String[0] : path.split("\\.", -1);
    }

    private void collect(Map<String, Object> node, String parent, int levels, List<String> fields) {
        Map<String, Object> properties = map(entry(node).get(PROPERTIES));
        if (properties == null || levels == 0) {
            return;
        }
        properties.forEach((name, value) -> {
            fields.add(parent + name);
            Map<String, Object> field = map(value);
            if (field != null) {
                collect(field, parent + name + '.', levels - 1, fields);
            }
        });
    }

    /** The definition of the node, and for a list that of its entries, because a path goes through a list. */
    private Map<String, Object> entry(Map<String, Object> node) {
        Map<String, Object> current = resolve(node);
        Map<String, Object> item = map(current.get("items"));
        return item == null ? current : entry(item);
    }

    /**
     * Replaces every description with the result of the operator (for instance message keys with their texts).
     *
     * @param resolve gives the new description of a description
     */
    public void rewriteDescriptions(UnaryOperator<String> resolve) {
        rewrite(root, resolve);
    }

    /** Lets every property of an output hold null, which output records produce for an absent value. */
    public void allowNullProperties() {
        nullable(root);
    }

    /** Makes no property of the output required, since a caller may keep some fields only. */
    public void allowFieldSelection() {
        optional(root);
    }

    private static void optional(Map<String, Object> node) {
        node.remove("required");
        for (String key : List.of(PROPERTIES, DEFS, "patternProperties")) {
            Map<String, Object> properties = map(node.get(key));
            if (properties != null) {
                properties.values().forEach(value -> visit(value, SchemaDocument::optional));
            }
        }
        for (String key : List.of("items", "additionalProperties", "anyOf", "oneOf", "allOf")) {
            visit(node.get(key), SchemaDocument::optional);
        }
    }

    /**
     * Wraps the current output object schema in the envelope of the application.
     *
     * @param envelope the envelope
     */
    public void wrapInEnvelope(ResultEnvelope envelope) {
        Object schemaUri = root.remove("$schema");
        Object defs = root.remove(DEFS);
        Map<String, Object> dataSchema = copy(root);
        dataSchema.put("type", "object");

        Map<String, Object> envelopeProps = new LinkedHashMap<>(envelope.properties());
        envelopeProps.put(envelope.dataProperty(), dataSchema);

        root.clear();
        if (schemaUri != null) {
            root.put("$schema", schemaUri);
        }
        if (defs != null) {
            root.put(DEFS, defs);
        }
        root.put("type", "object");
        root.put("additionalProperties", Boolean.FALSE);
        root.put("required", envelope.required());
        root.put(PROPERTIES, copy(envelopeProps));
    }

    private List<Map<String, Object>> nodes(String path) {
        List<Map<String, Object>> current = List.of(root);
        for (SlotPath.Segment segment : SlotPath.parse(path)) {
            List<Map<String, Object>> next = new ArrayList<>();
            for (Map<String, Object> node : current) {
                for (Map<String, Object> candidate : variants(resolve(node))) {
                    Map<String, Object> properties = map(candidate.get(PROPERTIES));
                    Map<String, Object> field = map(properties == null ? null : properties.get(segment.name()));
                    if (field == null) {
                        continue;
                    }
                    Map<String, Object> target = segment.item() ? map(resolve(field).get("items")) : field;
                    if (target != null) {
                        next.addAll(segment.selectsVariant() ? branches(target, segment) : List.of(resolve(target)));
                    }
                }
            }
            if (next.isEmpty()) {
                return List.of();
            }
            current = next;
        }
        return current;
    }

    /**
     * The branches of the union at {@code union} that are the variant the step names: those whose type key holds that
     * name as its constant. The generator gives a variant as its definition and the constant of the type key, merged
     * into one object or side by side in an {@code allOf}, the definition inline or as a {@code $ref}.
     */
    private List<Map<String, Object>> branches(Map<String, Object> union, SlotPath.Segment segment) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Object> resolved = resolve(union);
        for (String keyword : List.of("anyOf", "oneOf")) {
            if (resolved.get(keyword) instanceof List<?> alternatives) {
                for (Object alternative : alternatives) {
                    Map<String, Object> branch = map(alternative);
                    String key = segment.typeKey();
                    String name = segment.typeName();
                    if (branch != null && key != null && name != null && names(branch, key, name)) {
                        out.addAll(parts(branch));
                    }
                }
            }
        }
        return out;
    }

    /** The objects a branch is made of: the branch, its definition, and the definition of each part of its {@code allOf}. */
    private List<Map<String, Object>> parts(Map<String, Object> branch) {
        List<Map<String, Object>> parts = new ArrayList<>(List.of(branch));
        Map<String, Object> definition = resolve(branch);
        if (definition != branch) {
            parts.add(definition);
        }
        if (branch.get("allOf") instanceof List<?> all) {
            for (Object part : all) {
                Map<String, Object> object = map(part);
                if (object != null) {
                    parts.add(resolve(object));
                }
            }
        }
        return parts;
    }

    /** Whether a part of the branch holds {@code name} as the constant of the type key. */
    private boolean names(Map<String, Object> branch, String key, String name) {
        for (Map<String, Object> part : parts(branch)) {
            Map<String, Object> properties = map(part.get(PROPERTIES));
            Map<String, Object> typeKey = properties == null ? null : map(properties.get(key));
            if (typeKey != null && (Objects.equals(name, typeKey.get("const"))
                    || Objects.equals(List.of(name), typeKey.get("enum")))) {
                return true;
            }
        }
        return false;
    }

    private List<Map<String, Object>> variants(Map<String, Object> resolved) {
        for (String keyword : List.of("anyOf", "oneOf")) {
            if (resolved.get(keyword) instanceof List<?> branches && !branches.isEmpty()) {
                List<Map<String, Object>> out = new ArrayList<>(branches.size());
                for (Object branch : branches) {
                    Map<String, Object> branchMap = map(branch);
                    if (branchMap != null) {
                        out.add(resolve(branchMap));
                    }
                }
                if (!out.isEmpty()) {
                    return out;
                }
            }
        }
        return List.of(resolved);
    }

    /** The definition a {@code $ref} points to, or the node itself. */
    private Map<String, Object> resolve(Map<String, Object> node) {
        Object ref = node.get("$ref");
        if (ref instanceof String text && text.startsWith("#/" + DEFS + "/")) {
            Map<String, Object> defs = map(root.get(DEFS));
            Map<String, Object> target = defs == null ? null : map(defs.get(text.substring(("#/" + DEFS + "/").length())));
            return target == null ? node : target;
        }
        return node;
    }

    private static void close(Map<String, Object> node) {
        // an object without listed properties is a map of free keys (a Map argument); it stays open
        if ("object".equals(node.get("type")) && node.containsKey(PROPERTIES)
                && !node.containsKey("additionalProperties")) {
            node.put("additionalProperties", Boolean.FALSE);
        }
        for (Object value : List.copyOf(node.values())) {
            visit(value, SchemaDocument::close);
        }
    }

    private static void rewrite(Map<String, Object> node, UnaryOperator<String> resolve) {
        for (Map.Entry<String, Object> entry : node.entrySet()) {
            if (DESCRIPTION.equals(entry.getKey()) && entry.getValue() instanceof String text) {
                entry.setValue(resolve.apply(text));
            } else {
                visit(entry.getValue(), child -> rewrite(child, resolve));
            }
        }
    }

    private static void nullable(Map<String, Object> node) {
        Map<String, Object> properties = map(node.get(PROPERTIES));
        if (properties != null) {
            properties.values().forEach(property -> {
                Map<String, Object> schema = map(property);
                if (schema != null && schema.get("type") instanceof String type && !"null".equals(type)) {
                    schema.put("type", List.of(type, "null"));
                }
            });
        }
        for (Object value : List.copyOf(node.values())) {
            visit(value, SchemaDocument::nullable);
        }
    }

    private static void visit(@Nullable Object value, Consumer<Map<String, Object>> action) {
        Map<String, Object> map = map(value);
        if (map != null) {
            action.accept(map);
        } else if (value instanceof List<?> list) {
            list.forEach(element -> visit(element, action));
        }
    }

    /**
     * The value as an object of the schema, or null if it is not one. Every map of the document is a {@link SchemaNode}
     * (the copy makes it so), so the type is told by the class of the value and not by a cast.
     */
    private static @Nullable Map<String, Object> map(@Nullable Object value) {
        return value instanceof SchemaNode node ? node : null;
    }

    private static SchemaNode copy(Map<?, ?> source) {
        SchemaNode out = new SchemaNode();
        source.forEach((key, value) -> out.put(String.valueOf(key), copyValue(value)));
        return out;
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return copy(map);
        }
        if (value instanceof List<?> list) {
            return new ArrayList<>(list.stream().map(SchemaDocument::copyValue).toList());
        }
        return value;
    }

    /** An object of a JSON schema: a map of keywords, and the class that tells the maps of the document from other values. */
    private static final class SchemaNode extends LinkedHashMap<String, Object> {

        @Serial
        private static final long serialVersionUID = 1L;
    }
}
