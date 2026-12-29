// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import java.util.Objects;

import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectWriter;

/**
 * JSON in the form of a file that is committed to a repository: two-space indent, {@code "key": value}, empty containers on one line,
 * a final newline. Jackson's default pretty printer puts a space before the colon and a space inside an empty container, so a file it rewrote would differ in
 * every line; the printer here is Jackson's own, set to this form ({@link Separators}, {@link DefaultIndenter}).
 */
public final class PrettyJson {
    private static final ObjectWriter WRITER;

    static {
        DefaultIndenter indent = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter(Separators.createDefaultInstance()
                .withObjectNameValueSpacing(Separators.Spacing.AFTER)
                .withObjectEmptySeparator("")
                .withArrayEmptySeparator(""))
                .withObjectIndenter(indent)
                .withArrayIndenter(indent);
        WRITER = Json.MAPPER.writer().with(printer);
    }

    private PrettyJson() {
    }

    /**
     * Formats {@code value} in the committed JSON form, ending with a single newline.
     *
     * @param value the JSON node to format
     * @return the formatted JSON text with a trailing newline
     * @throws NullPointerException when {@code value} is {@code null}
     */
    public static String text(JsonNode value) {
        Objects.requireNonNull(value, "value");
        return WRITER.writeValueAsString(value) + "\n";
    }
}
