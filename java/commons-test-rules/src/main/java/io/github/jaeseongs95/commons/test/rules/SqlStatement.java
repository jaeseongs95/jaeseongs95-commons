// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.nio.file.Path;

/**
 * One piece of text of a source that may be a SQL statement.
 *
 * @param file the file it is in
 * @param line the line on which it begins, counted from one
 * @param text the text
 */
public record SqlStatement(Path file, int line, String text) {

    @Override
    public String toString() {
        return file + ":" + line + ": " + text.strip().replaceAll("\\s+", " ");
    }
}
