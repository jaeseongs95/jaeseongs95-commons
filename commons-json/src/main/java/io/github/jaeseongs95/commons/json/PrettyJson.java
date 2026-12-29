// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.json;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.JsonNode;

/**
 * JSON in the form of a file that is committed to a repository: two-space indent, {@code "key": value}, empty containers on one line,
 * a final newline. Jackson's default pretty printer puts a space before the colon and a space inside an empty container, so a file it rewrote would differ in
 * every line; the printer here is Jackson's own, set to this form ({@link Separators}, {@link DefaultIndenter}).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PrettyJson {
    /** The text of {@code value} in this form, ending in a newline. */
    public static String text(JsonNode value) {
        DefaultIndenter indent = new DefaultIndenter("  ", "\n");
        DefaultPrettyPrinter printer = new DefaultPrettyPrinter(Separators.createDefaultInstance()
                .withObjectNameValueSpacing(Separators.Spacing.AFTER).withObjectEmptySeparator("").withArrayEmptySeparator(""))
                .withObjectIndenter(indent).withArrayIndenter(indent);
        return Json.MAPPER.writer().with(printer).writeValueAsString(value) + "\n";
    }
}
