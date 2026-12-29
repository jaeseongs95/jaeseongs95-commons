// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test;

import java.nio.file.Path;
import java.util.StringJoiner;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The names of a relative path joined by {@code /}: the one spelling a test compares a relative path in, the same on every system. The names are taken from the path itself,
 * so a backslash in a name (a letter of the name where the file system is not Windows) stays a letter; the text of the path is never rewritten.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PathNames {
    /** {@code a/b/c} for the relative path of the names a, b and c; the empty text for the empty path. */
    public static String slashed(Path relative) {
        if (relative.isAbsolute() || relative.getRoot() != null) {
            throw new IllegalArgumentException("a relative path is joined, not " + relative);
        }
        StringJoiner names = new StringJoiner("/");
        for (Path name : relative) {
            names.add(name.toString());
        }
        return names.toString();
    }
}
