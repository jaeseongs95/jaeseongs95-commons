// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring.web;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import org.springframework.util.StringUtils;
import org.springframework.web.util.UriUtils;

import io.github.jaeseongs95.commons.base.LocalAddress;

/**
 * Reads the address of a list page that a request sent back, such as the place a form returns to: only the path of that very list is accepted, with or without a query.
 * Which characters an address may hold is the rule of {@link LocalAddress}: no control character, no backslash and no fragment. An application that follows such an
 * address makes it again from the values read ({@link QueryAddress}) and never redirects to the text as it came. Needs spring-web on the class path.
 */
public final class ListAddress {
    private ListAddress() {
    }

    /**
     * Whether the address is the path of the list, alone or followed by a query. It sets no length limit of its own.
     *
     * @param list the path of the list
     * @param address the address that was sent, or {@code null}
     * @return {@code true} for the list and nothing else: no other path, host or scheme
     */
    public static boolean isListOf(String list, @Nullable String address) {
        Objects.requireNonNull(list, "list");
        return address != null && LocalAddress.isLocal(address, Integer.MAX_VALUE) && address.startsWith(list)
                && (address.length() == list.length() || address.charAt(list.length()) == '?');
    }

    /**
     * The query of an address of the list. Names and values are decoded as UTF-8, a {@code +} being a space; a blank value is left out.
     *
     * @param text the address that was sent, or {@code null}
     * @param path the path of the list
     * @param names the parameters the list knows
     * @param maxLength the most {@code char} units the address may have
     * @return the parameters, empty when the text is no address of the list, is longer than {@code maxLength}, names a parameter that is not one of {@code names} or holds
     *         a broken escape
     * @throws IllegalArgumentException when {@code maxLength} is less than 1
     */
    public static Optional<Query> parse(@Nullable String text, String path, Set<String> names, int maxLength) {
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive: " + maxLength);
        }
        if (text == null || !LocalAddress.isLocal(text, maxLength) || !isListOf(path, text)) {
            return Optional.empty();
        }
        Map<String, List<String>> parameters = new LinkedHashMap<>();
        String query = text.length() == path.length() ? "" : text.substring(path.length() + 1);
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int equals = pair.indexOf('=');
            String name;
            String value;
            try {
                name = decode(equals < 0 ? pair : pair.substring(0, equals));
                value = equals < 0 ? "" : decode(pair.substring(equals + 1));
            } catch (IllegalArgumentException damaged) {
                return Optional.empty();
            }
            if (!names.contains(name)) {
                return Optional.empty();
            }
            if (StringUtils.hasText(value)) {
                parameters.computeIfAbsent(name, ignored -> new ArrayList<>()).add(value);
            }
        }
        return Optional.of(new Query(parameters));
    }

    private static String decode(String text) {
        return UriUtils.decode(text.replace("+", " "), StandardCharsets.UTF_8);
    }

    /**
     * The decoded values of each parameter of an address, in the order of the address.
     *
     * @param parameters the values of each parameter
     */
    public record Query(Map<String, List<String>> parameters) {

        /** Keeps an unchangeable copy that has the same order. */
        public Query {
            Map<String, List<String>> copy = new LinkedHashMap<>();
            parameters.forEach((name, values) -> copy.put(name, List.copyOf(values)));
            parameters = Collections.unmodifiableMap(copy);
        }

        /**
         * The first value of a parameter.
         *
         * @param name the parameter
         * @return the value, or {@code null} when the address has none
         */
        public @Nullable String first(String name) {
            List<String> values = parameters.get(name);
            return values == null || values.isEmpty() ? null : values.getFirst();
        }

        /**
         * Every value of a parameter.
         *
         * @param name the parameter
         * @return the values, none when the address has none
         */
        public List<String> all(String name) {
            return parameters.getOrDefault(name, List.of());
        }
    }
}
