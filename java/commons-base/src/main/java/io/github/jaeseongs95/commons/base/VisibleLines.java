// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** The lines of what a program wrote, as they may be shown to a person: a program ends with its error, and a log before it can be long. */
public final class VisibleLines {
    /** What a terminal acts on instead of showing it: a whole escape sequence, or a control or format character alone. */
    private static final Pattern CONTROL = Pattern.compile("\\x1B\\[[0-?]*[ -/]*[@-~]|[\\p{Cc}\\p{Cf}]");

    private VisibleLines() {
    }

    /**
     * The last lines of some texts.
     *
     * @param lines the lines kept, in their order
     * @param omitted how many lines before them were left out; a caller that shows the lines says so
     */
    public record Tail(List<String> lines, int omitted) {
        /**
         * Copies the lines.
         *
         * @param lines the lines kept
         * @param omitted the number left out
         */
        public Tail {
            lines = List.copyOf(lines);
        }
    }

    /**
     * The last lines that are not blank of the texts, one text after the other. Each ANSI escape sequence and each other control or format character becomes a space,
     * and white space at the end of a line is removed.
     *
     * @param maxLines the most lines to keep, not negative
     * @param texts the texts, such as the standard output and the standard error of a program
     * @return the lines and the number of lines left out
     * @throws IllegalArgumentException when {@code maxLines} is negative
     */
    public static Tail last(int maxLines, String... texts) {
        if (maxLines < 0) {
            throw new IllegalArgumentException("maxLines must not be negative: " + maxLines);
        }
        List<String> lines = Arrays.stream(texts).flatMap(String::lines).map(line -> CONTROL.matcher(line).replaceAll(" ").stripTrailing())
                .filter(line -> !line.isBlank()).toList();
        int omitted = Math.max(0, lines.size() - maxLines);
        return new Tail(lines.subList(omitted, lines.size()), omitted);
    }
}
