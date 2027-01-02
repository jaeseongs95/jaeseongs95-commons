// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The scripts of this package, which are files beside its classes, and how they are run in a page. */
final class Scripts {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<String, String> SOURCES = new ConcurrentHashMap<>();

    private Scripts() {
    }

    /**
     * The expression that runs the files, joined in their order, as the body of one function, which gets {@code args} as its
     * argument {@code args}.
     */
    static String expression(Map<String, ?> args, String... files) {
        return expression(args, "", files);
    }

    /** As {@link #expression(Map, String...)}, with {@code last} as the end of the body of the function. */
    static String expression(Map<String, ?> args, String last, String[] files) {
        StringBuilder body = new StringBuilder("((args) => {\n");
        for (String file : files) {
            body.append(SOURCES.computeIfAbsent(file, Scripts::read)).append('\n');
        }
        return body.append(last).append("\n})(").append(JSON.writeValueAsString(args)).append(')').toString();
    }

    static JsonNode run(DevToolsBrowser browser, Map<String, ?> args, String... files) {
        return browser.evaluate(expression(args, files));
    }

    /** The texts of an array that a script returned. */
    static List<String> texts(JsonNode found) {
        List<String> texts = new ArrayList<>();
        found.forEach(one -> texts.add(one.asString()));
        return List.copyOf(texts);
    }

    /** The text as a string of a script. */
    static String quoted(String text) {
        return JSON.writeValueAsString(text);
    }

    private static String read(String file) {
        try (InputStream in = Objects.requireNonNull(Scripts.class.getResourceAsStream(file + ".js"), () -> "no script " + file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("cannot read the script " + file, failure);
        }
    }
}
