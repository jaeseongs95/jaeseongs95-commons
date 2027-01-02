// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

/** The address of a page with a query, so that every link of an application writes a value in the same way. Needs spring-web on the class path. */
public final class QueryAddress {
    private QueryAddress() {
    }

    /**
     * The path with the parameters in the order of the map. A value that is {@code null} or blank is left out, and a collection writes its parameter once for each of its
     * values. Names and values are percent-encoded as UTF-8; a {@code +} is written {@code %2B}, because the server that reads a query takes a plus for a space.
     *
     * @param path the path of the page, such as {@code /items}
     * @param parameters the parameters; each value is a value, a collection of values or {@code null}
     * @return the encoded address
     */
    public static String of(String path, Map<String, ? extends @Nullable Object> parameters) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromPath(path);
        parameters.forEach((name, value) -> {
            for (Object one : value instanceof Collection<?> many ? many : Collections.singletonList(value)) {
                if (one != null && StringUtils.hasText(one.toString())) {
                    uri.queryParam(name, one);
                }
            }
        });
        return uri.build().encode().toUriString().replace("+", "%2B");
    }
}
