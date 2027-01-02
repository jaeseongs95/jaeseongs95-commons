// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpMethod;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** The routes of an application, from the mapping that Spring MVC serves from: a route that is added is in the list by itself. */
public final class MappedRoutes {

    // a variable of a pattern, which may hold a regular expression with braces of its own: {id:[0-9]{3}}
    private static final Pattern VARIABLE = Pattern.compile("\\{(?:[^{}/]|\\{[^{}/]*})*}");

    private MappedRoutes() {
    }

    /**
     * One route.
     *
     * @param method how it is asked
     * @param pattern the pattern of its address
     * @param readsFields whether the handler binds fields from a request body
     */
    public record Route(HttpMethod method, String pattern, boolean readsFields) {

        /**
         * Whether the method of the route may change something.
         *
         * @return false for GET, HEAD, OPTIONS and TRACE
         */
        public boolean writes() {
            return !(method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS || method == HttpMethod.TRACE);
        }

        /**
         * An address of the route.
         *
         * @param value what every variable of the pattern is replaced by, as it is
         * @return the address
         */
        public String address(String value) {
            return VARIABLE.matcher(pattern).replaceAll(Matcher.quoteReplacement(value));
        }

        @Override
        public String toString() {
            return method + " " + pattern;
        }
    }

    /**
     * The routes of the handlers that a test names, sorted by method and pattern. A mapping that names no method answers every one and is listed with each. An empty answer fails, so a test
     * that asks every route never passes by asking none.
     *
     * @param mapping the handler mapping of the application
     * @param handlers which controller classes belong to the application, without those of libraries and of the test
     * @return the routes
     * @throws AssertionError if there is none
     */
    public static List<Route> of(RequestMappingHandlerMapping mapping, Predicate<Class<?>> handlers) {
        List<Route> routes = new ArrayList<>();
        mapping.getHandlerMethods().forEach((info, handler) -> {
            if (handlers.test(handler.getBeanType())) {
                var named = info.getMethodsCondition().getMethods();
                for (String pattern : info.getPatternValues()) {
                    for (RequestMethod method : named.isEmpty() ? List.of(RequestMethod.values()) : List.copyOf(named)) {
                        routes.add(new Route(method.asHttpMethod(), pattern, readsFields(handler)));
                    }
                }
            }
        });
        if (routes.isEmpty()) {
            throw new AssertionError("the mapping has no route of the asked handlers");
        }
        return routes.stream().distinct().sorted(Comparator.comparing(Route::toString)).toList();
    }

    /** A body that is taken as a text or as bytes has no fields. */
    private static boolean readsFields(HandlerMethod handler) {
        return Arrays.stream(handler.getMethodParameters()).anyMatch(parameter -> parameter.hasParameterAnnotation(RequestBody.class)
                && parameter.getParameterType() != String.class && parameter.getParameterType() != byte[].class);
    }
}
