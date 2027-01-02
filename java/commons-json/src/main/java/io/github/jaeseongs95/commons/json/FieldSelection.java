// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The members of an answer that a caller asked for, each written as names joined by dots: a path keeps that member and everything below it, and a path through an array
 * names a member of each of its elements. A selection is immutable and can be used by many threads.
 */
public final class FieldSelection {
    /** Names joined by dots. Every quantifier is possessive, so a long text is read once. */
    private static final Pattern FIELD_PATH = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*+(?:\\.[A-Za-z_][A-Za-z0-9_]*+)*+");
    private static final TypeReference<Map<String, @Nullable Object>> OBJECT = new TypeReference<>() {
    };
    private static final FieldSelection WHOLE = new FieldSelection(new Node());

    private final Node root;

    private FieldSelection(Node root) {
        this.root = root;
    }

    /** The members that stay beside the selected ones, such as the mark that a list was cut. */
    @FunctionalInterface
    public interface AlwaysKept {
        /**
         * Asked for each object that the selection narrows.
         *
         * @param selected the member names that the paths select of this object, whether it has them or not
         * @param object the object before it is narrowed; not to be changed
         * @param root whether this object is the answer itself, not one inside it
         * @return the names of further members to keep; one that the object does not have is passed over
         */
        Collection<String> names(Set<String> selected, Map<?, ?> object, boolean root);
    }

    /**
     * The selection of a caller who asked for no members: {@link #project} gives the answer as it is.
     *
     * @return that selection
     */
    public static FieldSelection whole() {
        return WHOLE;
    }

    /**
     * Reads the paths that a caller sent. Neither their number nor their length is limited; a caller who has a limit checks it on the request.
     *
     * @param paths the paths, as they were read from JSON
     * @param supported whether the answer can have the member that a path of the right form names
     * @return the selection
     * @throws FieldSelectionException when there is no path, one is not a text, or one has another form or is not supported
     */
    public static FieldSelection parse(List<?> paths, Predicate<String> supported) {
        Objects.requireNonNull(paths, "paths");
        Objects.requireNonNull(supported, "supported");
        if (paths.isEmpty()) {
            throw new FieldSelectionException(FieldSelectionException.Reason.EMPTY, "");
        }
        Node root = new Node();
        for (Object raw : paths) {
            if (!(raw instanceof String path)) {
                throw new FieldSelectionException(FieldSelectionException.Reason.NOT_TEXT, "");
            }
            if (!FIELD_PATH.matcher(path).matches() || !supported.test(path)) {
                throw new FieldSelectionException(FieldSelectionException.Reason.UNKNOWN, path);
            }
            root.add(path.split("\\."));
        }
        return new FieldSelection(root);
    }

    /**
     * Narrows an answer to the selected members, in the order the paths named them, then those that are always kept. A member the answer does not have is left out, a
     * {@code null} stays {@code null}, and a value that is no object where a path goes on below it becomes an empty object.
     *
     * @param output the answer, which {@code mapper} can turn into a JSON object
     * @param mapper turns the answer into maps and lists
     * @param alwaysKept names the members that stay beside the selected ones
     * @return the answer itself for {@link #whole}, otherwise a new map
     * @throws tools.jackson.core.JacksonException when {@code mapper} cannot turn the answer into an object
     */
    public Object project(Object output, JsonMapper mapper, AlwaysKept alwaysKept) {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(alwaysKept, "alwaysKept");
        if (root.children.isEmpty()) {
            return output;
        }
        return root.takeProperties(mapper.convertValue(output, OBJECT), alwaysKept, true);
    }

    /** One name of the selected paths. */
    private static final class Node {
        private final Map<String, Node> children = new LinkedHashMap<>();
        private boolean entire;

        void add(String[] path) {
            // a loop: a path may have more names than the stack has frames
            Node node = this;
            for (String name : path) {
                if (node.entire) {
                    return;
                }
                node = node.children.computeIfAbsent(name, ignored -> new Node());
            }
            node.entire = true;
            node.children.clear();
        }

        // Recurses no deeper than the answer is nested.
        private @Nullable Object take(@Nullable Object source, AlwaysKept alwaysKept) {
            if (entire || source == null) {
                return source;
            }
            if (source instanceof List<?> rows) {
                return rows.stream().map(row -> take(row, alwaysKept)).toList();
            }
            return source instanceof Map<?, ?> properties ? takeProperties(properties, alwaysKept, false) : Map.of();
        }

        Map<String, @Nullable Object> takeProperties(Map<?, ?> properties, AlwaysKept alwaysKept, boolean root) {
            Map<String, @Nullable Object> selected = new LinkedHashMap<>();
            children.forEach((name, child) -> {
                if (properties.containsKey(name)) {
                    selected.put(name, child.take(properties.get(name), alwaysKept));
                }
            });
            for (String name : alwaysKept.names(Collections.unmodifiableSet(children.keySet()), Collections.unmodifiableMap(properties), root)) {
                if (properties.containsKey(name) && !selected.containsKey(name)) {
                    selected.put(name, properties.get(name));
                }
            }
            return selected;
        }
    }
}
