// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.browser.audit;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import io.github.jaeseongs95.commons.test.browser.DevToolsBrowser;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The scripts of this package, which are files beside its classes, and how they are run in a page. */
final class Scripts {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<String, String> SOURCES = new ConcurrentHashMap<>();
    private static final Pattern DASHED = Pattern.compile("-([a-z])");

    private Scripts() {
    }

    /**
     * The expression that runs the files. Each file declares functions and does nothing else. The files are joined in their
     * order inside one function, so that the page keeps none of their names, and the function that is named like the last file
     * in camel case ({@code tabStep} for {@code tab-step}) is called with {@code args}; its answer is that of the expression.
     */
    static String expression(Map<String, ?> args, String... files) {
        StringBuilder body = new StringBuilder("((args) => {\n");
        for (String file : files) {
            body.append(SOURCES.computeIfAbsent(file, Scripts::read)).append('\n');
        }
        return body.append("return ").append(functionOf(files[files.length - 1])).append("(args);\n})(")
                .append(JSON.writeValueAsString(args)).append(')').toString();
    }

    private static String functionOf(String file) {
        return DASHED.matcher(file).replaceAll(dashed -> dashed.group(1).toUpperCase(Locale.ROOT));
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
