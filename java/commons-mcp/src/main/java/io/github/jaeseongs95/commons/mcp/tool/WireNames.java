// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import org.springframework.util.ReflectionUtils;

/** The keys that Jackson reads for the declarations of a tool. An annotation without a name means the default name of Jackson, not an empty key. */
public final class WireNames {

    private WireNames() {
    }

    /**
     * The key of a record component: the name of its {@code @JsonProperty}, or its own. {@code @JsonProperty} has no record component among its targets, so the
     * compiler leaves it on the field of the component and not on the component.
     *
     * @param component a record component
     * @return its key
     */
    public static String of(RecordComponent component) {
        Field field = Objects.requireNonNull(ReflectionUtils.findField(component.getDeclaringRecord(), component.getName()), component.getName());
        return of(field);
    }

    /**
     * The key of a field: the name of its {@code @JsonProperty}, or its own.
     *
     * @param field a field
     * @return its key
     */
    public static String of(Field field) {
        JsonProperty wire = field.getAnnotation(JsonProperty.class);
        return wire == null || wire.value().isEmpty() ? field.getName() : wire.value();
    }

    /**
     * The key that names the variant of a union: the one of its {@code @JsonTypeInfo}, or the default of the kind of name.
     *
     * @param union the annotation of the union
     * @return the key
     */
    public static String typeKey(JsonTypeInfo union) {
        return union.property().isEmpty() ? union.use().getDefaultPropertyName() : union.property();
    }
}
