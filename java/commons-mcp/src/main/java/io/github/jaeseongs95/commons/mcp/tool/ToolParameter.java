// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.mcp.tool;

import java.lang.reflect.Parameter;
import java.lang.reflect.Type;

import org.springframework.core.ResolvableType;

/**
 * One parameter of a tool method.
 *
 * @param name the wire key, which is the parameter name
 * @param required whether a call must carry it
 * @param type its type
 * @param structured whether the type is an object or an array, so that a text is refused as the wrong type
 */
public record ToolParameter(String name, boolean required, Type type, boolean structured) {

    /**
     * The parameter of a method. A text, a boolean and a number are not structured.
     *
     * @param parameter a parameter of a class compiled with {@code -parameters}
     * @param required whether a call must carry it
     * @return the parameter
     */
    public static ToolParameter of(Parameter parameter, boolean required) {
        Class<?> raw = ResolvableType.forType(parameter.getParameterizedType()).resolve(Object.class);
        boolean scalar = raw == String.class || raw == Boolean.class || Number.class.isAssignableFrom(raw);
        return new ToolParameter(parameter.getName(), required, parameter.getParameterizedType(), !scalar);
    }
}
