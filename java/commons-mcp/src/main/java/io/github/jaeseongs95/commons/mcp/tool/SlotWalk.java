// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.github.jaeseongs95.commons.mcp.schema.SlotPath;
import org.springframework.core.ResolvableType;

/**
 * Visits every place of the input schema of a tool method that a declaration can annotate: each parameter, each component of a record (also of a record in a
 * list) and, for a union declared with {@code @JsonTypeInfo} and {@code @JsonSubTypes}, each place of each variant, the fields of a variant that is a class
 * included. A place of one variant is the place of that variant only: two variants may hold a key of the same name with another meaning.
 */
public final class SlotWalk {

    /** Looks at one place. */
    @FunctionalInterface
    public interface Visitor {

        /**
         * Looks at one place.
         *
         * @param parameter the name of the parameter that holds the place
         * @param path the {@link SlotPath} of the place
         * @param element what declares it, to read its annotations from
         */
        void visit(String parameter, String path, AnnotatedElement element);
    }

    private SlotWalk() {
    }

    /**
     * Visits the places of the method. The parameter names are the wire keys, so the class is compiled with {@code -parameters}.
     *
     * @param method a tool method
     * @param visitor looks at each place
     * @throws IllegalStateException when a variant of a union has no name
     */
    public static void walk(Method method, Visitor visitor) {
        for (Parameter parameter : method.getParameters()) {
            collect(parameter.getName(), parameter.getName(), parameter, parameter.getParameterizedType(), visitor);
        }
    }

    private static void collect(String parameter, String path, AnnotatedElement element, Type type, Visitor visitor) {
        ResolvableType resolvable = ResolvableType.forType(type);
        Class<?> raw = resolvable.resolve(Object.class);
        boolean list = List.class.isAssignableFrom(raw);
        String here = list ? path + "[]" : path;
        visitor.visit(parameter, here, element);
        Class<?> inner = list ? resolvable.getGeneric(0).resolve(Object.class) : raw;
        if (inner.isRecord()) {
            collectMembers(parameter, here, inner, visitor);
            return;
        }
        JsonSubTypes subTypes = inner.getAnnotation(JsonSubTypes.class);
        JsonTypeInfo typeInfo = inner.getAnnotation(JsonTypeInfo.class);
        if (subTypes == null || typeInfo == null) {
            return;
        }
        String key = WireNames.typeKey(typeInfo);
        for (JsonSubTypes.Type sub : subTypes.value()) {
            if (sub.name().isEmpty()) {
                throw new IllegalStateException("a variant of " + inner.getName() + " without a name: " + sub.value().getName());
            }
            collectMembers(parameter, SlotPath.variant(here, key, sub.name()), sub.value(), visitor);
        }
    }

    private static void collectMembers(String parameter, String here, Class<?> type, Visitor visitor) {
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                collect(parameter, here + "." + WireNames.of(component), component, component.getGenericType(), visitor);
            }
            return;
        }
        for (Field field : VariantFields.of(type)) {
            collect(parameter, here + "." + WireNames.of(field), field, field.getGenericType(), visitor);
        }
    }
}
