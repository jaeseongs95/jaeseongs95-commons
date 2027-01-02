// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.lang.reflect.RecordComponent;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.method.HandlerMethod;

/**
 * Names a refused field of a request as the request names it. An application may refuse a value under its own name for it ({@code name_ko}, {@code project_id}), which the
 * caller never wrote. Needs Web MVC on the class path.
 */
public final class RequestFieldNames {
    private static final Pattern WORD_START = Pattern.compile("_([a-z0-9])");

    private RequestFieldNames() {
    }

    /**
     * The path of a refused field with the name its request body gives it. Only the first name of the path is replaced: what follows is an index or the name of a value
     * inside the field. The field is looked for in the record of each {@code @RequestBody} parameter, by its {@link WireName} or by its name in camel case, and then
     * inside its nested records, as {@code attributes.atrb01}; a field that none has is written in camel case. A name the caller made up must not be passed here.
     *
     * @param path the path under the name of the application, such as {@code name_ko} or {@code attributes[0].value}
     * @param handler the handler method of the request
     * @return the path under the name of the request
     */
    public static String resolve(String path, HandlerMethod handler) {
        int end = 0;
        while (end < path.length() && path.charAt(end) != '.' && path.charAt(end) != '[') {
            end++;
        }
        String field = path.substring(0, end);
        for (MethodParameter parameter : handler.getMethodParameters()) {
            String found = parameter.hasParameterAnnotation(RequestBody.class) ? find(parameter.getParameterType(), field, new HashSet<>()) : null;
            if (found != null) {
                return found + path.substring(end);
            }
        }
        return camelCase(field) + path.substring(end);
    }

    // seen: a record may hold another of its own type
    private static @Nullable String find(Class<?> body, String field, Set<Class<?>> seen) {
        if (!body.isRecord() || !seen.add(body)) {
            return null;
        }
        for (RecordComponent component : body.getRecordComponents()) {
            WireName named = component.getAnnotation(WireName.class);
            if (Objects.equals(named == null ? component.getName() : named.value(), named == null ? camelCase(field) : field)) {
                return component.getName();
            }
        }
        for (RecordComponent component : body.getRecordComponents()) {
            String nested = find(component.getType(), field, seen);
            if (nested != null) {
                return component.getName() + "." + nested;
            }
        }
        return null;
    }

    private static String camelCase(String name) {
        return WORD_START.matcher(name).replaceAll(match -> match.group(1).toUpperCase(Locale.ROOT));
    }
}
